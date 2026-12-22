"""Outbox của ai-service (docs/kafka/events.md, mục "Producer"): ghi outbox_events trong cùng transaction với
kết quả, task nền đẩy lên Kafka với acks=all và idempotence. Không log payload (P13)."""
import asyncio
import json
import logging
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

from aiokafka import AIOKafkaProducer
from sqlalchemy import text
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

log = logging.getLogger("meetmate.ai.outbox")
RETRY_DELAY_SECONDS = 30
_last_created = datetime.min


def _created_at(occurred_at: datetime) -> datetime:
    """Luôn tăng trong một tiến trình: đồng hồ Windows nhảy từng bước vài ms, hai message ghi liền nhau trùng mốc
    thì publisher đẩy sai thứ tự."""
    global _last_created
    _last_created = max(occurred_at.astimezone(timezone.utc).replace(tzinfo=None),
                        _last_created + timedelta(microseconds=1))
    return _last_created


def _json_default(value: Any) -> str:
    if isinstance(value, uuid.UUID):
        return str(value)
    if isinstance(value, datetime):
        return value.astimezone(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")
    raise TypeError(f"Cannot serialize {type(value).__name__}")


async def append(session: AsyncSession, event_type: str, key: uuid.UUID, occurred_at: datetime,
                 fields: dict[str, Any]) -> uuid.UUID:
    """Ghi một message vào outbox; gọi trong transaction đang mở. fields phải chứa trường khóa bằng key."""
    if key not in fields.values():
        raise ValueError(f"Payload of {event_type} must contain its Kafka key")
    message_id = uuid.uuid4()
    envelope = {"messageId": message_id, "eventType": event_type, "occurredAt": occurred_at, **fields}
    await session.execute(
        text("INSERT INTO outbox_events (id, aggregate_id, event_type, payload, status, created_at) "
             "VALUES (:id, :key, :type, :payload, 'PENDING', :at)"),
        {"id": str(message_id), "key": str(key), "type": event_type,
         "payload": json.dumps(envelope, default=_json_default, ensure_ascii=False),
         "at": _created_at(occurred_at)})
    return message_id


async def claim(session: AsyncSession, message_id: uuid.UUID, event_type: str) -> bool:
    """Claim dedup của consumer: True khi messageId chưa xử lý. Gọi trong transaction của handler."""
    result = await session.execute(
        text("INSERT IGNORE INTO processed_events (id, event_type, processed_at) VALUES (:id, :type, :at)"),
        {"id": str(message_id), "type": event_type, "at": datetime.now(timezone.utc).replace(tzinfo=None)})
    return result.rowcount == 1


class OutboxPublisher:
    """Đẩy outbox PENDING theo created_at; chỉ đánh PUBLISHED sau khi broker ACK. Lỗi thì dừng lô, thử lại sau
    30 giây và chỉ log lần đầu."""

    def __init__(self, sessions: async_sessionmaker, bootstrap_servers: str, interval: float) -> None:
        self._sessions = sessions
        self._bootstrap = bootstrap_servers
        self._interval = interval
        self._producer: AIOKafkaProducer | None = None
        self._failing = False

    async def run(self) -> None:
        while True:
            try:
                await self._publish_due()
                await asyncio.sleep(self._interval)
            except asyncio.CancelledError:
                raise
            except Exception as error:  # noqa: BLE001 - Kafka hoặc DB chưa sẵn sàng
                if not self._failing:
                    log.warning("Outbox publish failed, will retry: %s", type(error).__name__)
                    self._failing = True
                await self._close_producer()
                await asyncio.sleep(RETRY_DELAY_SECONDS)

    async def _publish_due(self) -> None:
        async with self._sessions() as session:
            for _ in range(100):
                row = (await session.execute(text(
                    "SELECT id, aggregate_id, event_type, payload FROM outbox_events "
                    "WHERE status = 'PENDING' ORDER BY created_at,id LIMIT 1 FOR UPDATE"))).first()
                if row is None:
                    break
                producer = await self._get_producer()
                payload = row.payload if isinstance(row.payload, str) else json.dumps(row.payload)
                await producer.send_and_wait(row.event_type, payload.encode(), key=row.aggregate_id.encode())
                await session.execute(text(
                    "UPDATE outbox_events SET status = 'PUBLISHED', published_at = UTC_TIMESTAMP(6) WHERE id = :id"),
                    {"id": row.id})
                await session.commit()
            if self._failing:
                log.info("Outbox publishing recovered")
                self._failing = False

    async def _get_producer(self) -> AIOKafkaProducer:
        if self._producer is None:
            producer = AIOKafkaProducer(bootstrap_servers=self._bootstrap, acks="all", enable_idempotence=True,
                                        request_timeout_ms=10000)
            await producer.start()
            self._producer = producer
        return self._producer

    async def _close_producer(self) -> None:
        if self._producer is not None:
            try:
                await self._producer.stop()
            finally:
                self._producer = None

    async def close(self) -> None:
        await self._close_producer()
