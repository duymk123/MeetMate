"""Chạy với NAM03_TEST_DB_URL trỏ tới MySQL test đã alembic upgrade head."""
import asyncio
import json
import os
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace
from uuid import UUID, uuid4

import pytest
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.api.transcripts import list_segments
from app.errors import BusinessError
from app.live.events import apply_event
from app.live.protocol import AudioError, Frame
from app.live.segments import save_segments
from app.live.speech import WordGroup
from app.live.store import AudioStore

URL = os.getenv("NAM03_TEST_DB_URL")
pytestmark = pytest.mark.skipif(not URL, reason="Cần MySQL test đã chạy migration")


def test_reconnect_pause_revocation_and_transactional_final():
    asyncio.run(exercise())


async def exercise():
    engine = create_async_engine(URL)
    sessions = async_sessionmaker(engine)
    meeting, user, other = map(str, (uuid4(), uuid4(), uuid4()))
    client = str(uuid4())
    start = datetime.now(timezone.utc) - timedelta(seconds=5)
    event = dict(meetingId=meeting, teamId=str(uuid4()), hostId=user, title="Kiểm thử", timezone="UTC",
                 captureMode="PER_DEVICE", llmMode="EXTERNAL_API", startedAt=start.isoformat(),
                 participants=[dict(userId=user, displayName="Nam"), dict(userId=other, displayName="Hà")])
    async def emit(topic, **fields):
        message = {**event, "eventType": topic, "messageId": str(uuid4()), "occurredAt": datetime.now(timezone.utc).isoformat(), **fields}
        await apply_event(sessions, message)
        await apply_event(sessions, message)
    class Objects:
        async def put(self, key, pcm):
            assert key.endswith(".pcm")
    store = AudioStore(sessions, Objects())
    try:
        await emit("meeting.resumed", offsetMs=600, meetingVersion=3)
        await emit("meeting.paused", offsetMs=300, meetingVersion=2)
        await emit("meeting.started", meetingVersion=1)
        stream = await store.open(event, user, client)
        frames = [Frame(i, i*200, bytes(6400)) for i in range(5)]
        ack, chunks = await store.save(stream, frames)
        assert ack == 4 and [(c.start, c.end) for c in chunks] == [(0, 300), (600, 1000)]
        resumed = await store.open(event, user, client)
        assert (resumed.id, resumed.ack) == (stream.id, 4)
        with pytest.raises(AudioError, match="DUPLICATE_STREAM"):
            await store.save(stream, frames)
        assert await store.save(resumed, frames) == (4, [])
        class Unavailable:
            async def put(self, key, pcm):
                raise AudioError("AI_SERVICE_UNAVAILABLE")
        with pytest.raises(AudioError, match="AI_SERVICE_UNAVAILABLE"):
            await AudioStore(sessions, Unavailable()).save(resumed, [Frame(5, 1000, bytes(6400))])
        async with sessions() as db:
            assert await db.scalar(text("SELECT last_acked_seq FROM audio_streams WHERE id=:s"), {"s": resumed.id}) == 4
        await save_segments(sessions, resumed, chunks, [WordGroup(600, 1000, "Xin chào", 0.70)], {})
        second = await store.open(event, other, str(uuid4()))
        _, audio = await store.save(second, [Frame(0, 600, bytes(6400))])
        await save_segments(sessions, second, audio, [WordGroup(600, 800, "Xin chào!", 0.91)], {})
        async with sessions() as db:
            rows = (await db.execute(text("SELECT status,speaker_user_id,id,duplicate_of_id FROM transcript_segments WHERE meeting_id=:m ORDER BY status"), {"m": meeting})).all()
            assert [(r.status, r.speaker_user_id) for r in rows] == [("DUPLICATE", user), ("FINAL", other)]
            assert rows[0].duplicate_of_id == rows[1].id
            events = (await db.execute(text("SELECT payload FROM outbox_events WHERE aggregate_id=:m"), {"m": meeting})).scalars().all()
            assert len(events) == 1
            payload = json.loads(events[0])
            assert (payload["speakerKey"], payload["segmentId"]) == ("user:" + other, rows[1].id)
        class Meetings:
            status = "JOINED"
            async def participant(self, meeting_id, uid):
                return {"status": self.status}
        meetings = Meetings()
        req = SimpleNamespace(app=SimpleNamespace(state=SimpleNamespace(meetings=meetings, sessions=sessions)))
        page = await list_segments(UUID(meeting), req, SimpleNamespace(user_id=UUID(user)), 0, 200, None)
        assert [s["speaker"]["displayName"] for s in page["segments"]] == ["Hà"]
        meetings.status = "REMOVED"
        with pytest.raises(BusinessError) as error:
            await list_segments(UUID(meeting), req, SimpleNamespace(user_id=UUID(user)), 0, 200, None)
        assert error.value.status == 404
        await emit("participant.left", userId=user, reason="REMOVED")
        with pytest.raises(AudioError, match="FORBIDDEN"):
            await store.save(resumed, frames)
        await emit("meeting.ended", meetingVersion=4, transcriptRetentionDays=90,
                   endedAt=(start + timedelta(milliseconds=1100)).isoformat())
        assert await store.check(second) == "ENDED"
        assert await store.save(second, [Frame(1, 1100, bytes(6400))]) == (0, [])
        ack, final_chunks = await store.save(second, [Frame(2, 1000, bytes(6400))])
        assert ack == 2 and final_chunks[0].end == 1100
        async with sessions() as db:
            assert await db.scalar(text("SELECT close_code FROM audio_streams WHERE id=:s"), {"s": second.id}) == 4410
    finally:
        await engine.dispose()
