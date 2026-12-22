"""Áp dụng mốc cuộc họp và thu hồi luồng. Chỉ commit offset sau transaction hoặc sau ACK của DLQ."""
import asyncio
import json
import logging
from datetime import timedelta
from uuid import UUID

from aiokafka import AIOKafkaConsumer, AIOKafkaProducer, TopicPartition
from sqlalchemy import text

from app.live.store import now, snapshot, utc
from app.messaging import topics
from app.retention import retention_days
from app.summary.jobs import enqueue
from app.messaging.outbox import claim

log = logging.getLogger(__name__)
STATES = {topics.MEETING_PAUSED: "PAUSED", topics.MEETING_RESUMED: "LIVE", topics.MEETING_ENDED: "ENDED"}


def envelope(topic, key, raw):
    event = json.loads(raw)
    if topic != event["eventType"] or key.decode() != str(UUID(event["meetingId"])):
        raise ValueError("INVALID_EVENT")
    UUID(event["messageId"])
    utc(event["occurredAt"])
    if topic == topics.PARTICIPANT_LEFT:
        UUID(event["userId"])
        if (event["reason"] not in {"REMOVED", "LEFT", "CONNECTION_TIMEOUT"} or
                event["meetingStatus"] not in {"SCHEDULED", "LIVE", "PAUSED", "ENDED", "CANCELLED"}):
            raise ValueError("INVALID_EVENT")
    else:
        if type(event["meetingVersion"]) is not int or event["meetingVersion"] < 0:
            raise ValueError("INVALID_EVENT")
        if topic in (topics.MEETING_STARTED, topics.MEETING_ENDED):
            for field in ("teamId", "hostId"):
                UUID(event[field])
            for field in ("title", "timezone", "captureMode", "llmMode"):
                if not isinstance(event[field], str):
                    raise ValueError("INVALID_EVENT")
            utc(event["startedAt"])
            if (event["captureMode"] not in {"PER_DEVICE", "ROOM", "HOST_LOOPBACK", "IMPORT"}
                    or event["llmMode"] not in {"EXTERNAL_API", "INTERNAL"}
                    or not isinstance(event["participants"], list) or not isinstance(event["focusPolicy"], dict)):
                raise ValueError("INVALID_EVENT")
        if topic == topics.MEETING_ENDED:
            utc(event["endedAt"])
            if "audioRetentionDays" in event:
                days = event["audioRetentionDays"]
                if type(days) is not int or not 0 <= days <= 30:
                    raise ValueError("INVALID_EVENT")
            if (type(event["transcriptRetentionDays"]) is not int
                    or event["endReason"] not in {"HOST_ENDED", "MAX_DURATION", "IMPORTED", "HOST_REMOVED"}
                    or not all(isinstance(event[k], list) for k in ("agenda", "bookmarks", "pauses"))):
                raise ValueError("INVALID_EVENT")
        elif topic == topics.MEETING_STARTED:
            utc(event["autoEndAt"])
        elif topic in STATES:
            UUID(event["changedBy"])
            if type(event["offsetMs"]) is not int or event["offsetMs"] < 0:
                raise ValueError("INVALID_EVENT")
    return event


async def apply_event(sessions, event):
    topic, meeting = event["eventType"], event["meetingId"]
    async with sessions.begin() as db:
        if not await claim(db, UUID(event["messageId"]), topic):
            return
        if topic == topics.PARTICIPANT_LEFT:
            # Một sự kiện cũ không được đóng lần vào lại sau occurredAt.
            at = utc(event["occurredAt"])
            await db.execute(text("""UPDATE audio_streams SET status='CLOSED',closed_at=:at,updated_at=:at,
                close_code=:code WHERE meeting_id=:m AND user_id=:user AND status='OPEN' AND opened_at<=:at"""),
                dict(at=at, m=meeting, user=event["userId"], code=4403 if event["reason"] == "REMOVED" else 4409))
            return
        version = event["meetingVersion"]
        if topic == topics.MEETING_ENDED:
            # Sự kiện cũ và file nhập chưa có chính sách tại lúc bắt đầu.
            audio_days = event.get("audioRetentionDays")
            if audio_days is None:
                audio_days = await retention_days(db)
        if topic in (topics.MEETING_STARTED, topics.MEETING_ENDED):
            await snapshot(db, event, version)
        context = (await db.execute(text("SELECT * FROM meeting_contexts WHERE meeting_id=:m FOR UPDATE"),
                                    {"m": meeting})).mappings().first()
        if topic in STATES:
            offset = event.get("offsetMs")
            if topic == topics.MEETING_ENDED:
                ended = utc(event["endedAt"])
                offset = round((ended - utc(event["startedAt"])).total_seconds() * 1000)
                days = event["transcriptRetentionDays"]
                await db.execute(text("""UPDATE meeting_contexts SET transcript_retention_days=:days,
                    transcript_expires_at=:transcript,
                    audio_retention_days=IF(status='ENDED',audio_retention_days,:policy),
                    audio_expires_at=IF(status='ENDED',audio_expires_at,:audio) WHERE meeting_id=:m
                    AND meeting_version<=:v"""),
                    dict(m=meeting, v=version, days=days, policy=event.get("audioRetentionDays"),
                         transcript=ended + timedelta(days=days),
                         audio=ended + timedelta(days=audio_days) if audio_days else None))
            await db.execute(text("""INSERT INTO audio_state_boundaries (meeting_id,meeting_version,offset_ms,state)
                VALUES (:m,:v,:offset,:state) ON DUPLICATE KEY UPDATE meeting_id=meeting_id"""),
                             dict(m=meeting, v=version, offset=offset, state=STATES[topic]))
        if context:
            latest = (await db.execute(text("""SELECT * FROM audio_state_boundaries WHERE meeting_id=:m
                ORDER BY meeting_version DESC LIMIT 1"""), {"m": meeting})).mappings().first()
            if latest and latest["meeting_version"] >= context["meeting_version"]:
                state = latest["state"]
                end = context["started_at"] + timedelta(milliseconds=latest["offset_ms"]) if state == "ENDED" else None
                await db.execute(text("""UPDATE meeting_contexts SET status=:state,meeting_version=:v,
                    ended_at=:end,updated_at=:at WHERE meeting_id=:m"""),
                    dict(m=meeting, state=state, v=latest["meeting_version"], end=end, at=now()))
                if state == "ENDED":
                    if topic == topics.MEETING_ENDED and version == latest["meeting_version"]:
                        await enqueue(db, event)
                    await db.execute(text("""UPDATE audio_streams SET status='CLOSED',close_code=4410,
                        closed_at=:end,updated_at=:at WHERE meeting_id=:m AND status='OPEN'"""),
                        dict(m=meeting, end=end, at=now()))
            elif version > context["meeting_version"]:
                await db.execute(text("UPDATE meeting_contexts SET meeting_version=:v WHERE meeting_id=:m"),
                                 dict(m=meeting, v=version))


async def consume(sessions, bootstrap):
    while True:
        consumer = AIOKafkaConsumer(*topics.CONSUMED, bootstrap_servers=bootstrap, group_id=topics.CONSUMER_GROUP,
                                    enable_auto_commit=False, auto_offset_reset="earliest")
        dlq = AIOKafkaProducer(bootstrap_servers=bootstrap, enable_idempotence=True)
        try:
            await consumer.start()
            await dlq.start()
            async for record in consumer:
                failure = None
                try:
                    event = envelope(record.topic, record.key, record.value)
                except (ValueError, TypeError, KeyError, AttributeError):
                    failure = "INVALID_EVENT"
                if not failure:
                    for delay in (0, 1, 2, 4):
                        await asyncio.sleep(delay)
                        try:
                            await apply_event(sessions, event)
                            break
                        except Exception:
                            if delay == 4:
                                failure = "PROCESSING_FAILED"
                if failure:
                    await dlq.send_and_wait(topics.DLQ, record.value, key=record.key,
                        headers=[("x-original-topic", record.topic.encode()), ("x-error-code", failure.encode())])
                await consumer.commit({TopicPartition(record.topic, record.partition): record.offset + 1})
        except Exception as error:
            log.warning("Consumer cuộc họp mất kết nối (%s)", type(error).__name__)
        finally:
            await consumer.stop()
            await dlq.stop()
        await asyncio.sleep(2)
