"""Chỉ bật với broker và database thử nghiệm riêng, không dùng topic chung."""
import asyncio
import json
import os
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import httpx
import pytest
from aiokafka import AIOKafkaConsumer, AIOKafkaProducer
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.config import Settings
from app.live.events import consume
from app.live.store import snapshot
from app.messaging.outbox import OutboxPublisher
from app.summary.jobs import run_worker

BOOTSTRAP = os.getenv("NAM08_TEST_KAFKA")
DB = os.getenv("NAM08_TEST_DB_URL")


@pytest.mark.skipif(not BOOTSTRAP or not DB, reason="Cần Kafka và MySQL riêng")
def test_summary_kafka(monkeypatch):
    async def post(self, url, **kwargs):
        reply = dict(overview="Tổng hợp", decisions=[], topics=[], openIssues=[])
        if kwargs["json"]["response_format"]["json_schema"]["name"] == "extraction":
            reply = {"items": [dict(title="Soạn tài liệu", description=None, priority="MEDIUM",
                                    assignee="P2", assigneeName="Minh", evidence=["S001"], quote="mẫu mẫu",
                                    dueDate=None, dueText=None, dueTime=None, confidence=0.85)]}
        return httpx.Response(200, request=httpx.Request("POST", url),
                              json={"choices": [{"message": {"content": json.dumps(reply)}}]})

    monkeypatch.setattr(httpx.AsyncClient, "post", post)
    asyncio.run(check())


async def check():
    engine = create_async_engine(DB, hide_parameters=True)
    sessions = async_sessionmaker(engine)
    settings = Settings(_env_file=None, llm_internal_model="test", llm_internal_base_url="http://local.test/v1")
    publisher = OutboxPublisher(sessions, BOOTSTRAP, 0.2)
    consumer = AIOKafkaConsumer("actionitems.extracted", "summary.generated", "processing.failed", "processing.progressed",
                                bootstrap_servers=BOOTSTRAP, group_id=None, auto_offset_reset="earliest",
                                enable_auto_commit=False)
    producer = AIOKafkaProducer(bootstrap_servers=BOOTSTRAP)
    tasks = []
    try:
        await producer.start()
        await consumer.start()
        event = json.loads((Path(__file__).resolve().parents[2] / "docs/kafka/samples/meeting.ended.json")
                           .read_text(encoding="utf8"))
        ok, short = str(uuid4()), str(uuid4())
        event.update(meetingId=ok, messageId=str(uuid4()), llmMode="INTERNAL",
                     endedAt=datetime.now(timezone.utc).isoformat())
        async with sessions.begin() as db:
            await snapshot(db, event, 1)
            await db.execute(text("""INSERT INTO transcript_segments
                (id,meeting_id,source,start_ms,end_ms,speaker_kind,speaker_user_id,text,confidence,created_at,updated_at)
                VALUES (:sid,:m,'LIVE',0,1000,'USER',:uid,:value,1,NOW(),NOW())"""),
                dict(sid=str(uuid4()), m=ok, uid=event["hostId"], value="mẫu " * 50))
        tasks = [asyncio.create_task(coro) for coro in (
            consume(sessions, BOOTSTRAP), publisher.run(), run_worker(SimpleNamespace(sessions=sessions), settings))]
        for payload in (event, event, event | dict(meetingId=short, messageId=str(uuid4()))):
            await producer.send_and_wait("meeting.ended", json.dumps(payload).encode(), key=payload["meetingId"].encode())
        received = []
        async with asyncio.timeout(45):
            async for message in consumer:
                data = json.loads(message.value)
                if data["meetingId"] not in (ok, short):
                    continue
                assert message.key.decode() == data["meetingId"]
                assert message.topic == data["eventType"]
                received.append((data["meetingId"], data.get("status") or data.get("reason") or message.topic))
                if message.topic == "actionitems.extracted":
                    assert data["teamId"] == event["teamId"] and data["hostId"] == event["hostId"]
                    assert data["items"][0]["suggestedAssigneeId"] == event["participants"][1]["userId"]
                    assert data["items"][0]["quote"] == "mẫu mẫu"
                if len(received) == 9:
                    break
        assert sorted(received) == sorted([(ok, "PENDING"), (ok, "SUMMARIZING"), (ok, "EXTRACTING"),
                                             (ok, "summary.generated"), (ok, "actionitems.extracted"),
                                             (ok, "COMPLETED"), (short, "PENDING"),
                                             (short, "SUMMARIZING"), (short, "INSUFFICIENT_CONTENT")])
    finally:
        for task in tasks:
            task.cancel()
        await asyncio.gather(*tasks, return_exceptions=True)
        await publisher.close()
        await producer.stop()
        await consumer.stop()
        await engine.dispose()
