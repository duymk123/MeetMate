"""NAM-04: chỉ dùng PCM tự tạo, DB và bucket kiểm thử riêng."""
import asyncio
import io
import os
import wave
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace
from urllib.parse import parse_qs, urlsplit
from uuid import UUID, uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors
from app.api import transcripts
from app.config import Settings
from app.live.playback import clip, live_pcm, purge_clips
from app.live.store import AudioObjects, AudioStore, now
from app.security import Actor, current_actor


class Body(io.BytesIO):
    def release_conn(self):
        pass


class Memory:
    def get_object(self, bucket, key, offset, length):
        return Body((key.encode() * 320)[offset:offset+length])

    def put_object(self, bucket, key, body, size, content_type):
        self.saved = body.read()


def test_clip_only_signed_for_selected_audio():
    objects = AudioObjects(Settings(minio_public_endpoint="https://files.example.test"))
    objects.client = Memory()
    chunks = [SimpleNamespace(start_ms=i, end_ms=i+10, size_bytes=320, object_key=key)
              for i, key in [(0, "a"), (12, "b")]]
    assert live_pcm(objects, chunks, 7, 16) == b"a"*96 + bytes(64) + b"b"*128
    response = clip(objects, SimpleNamespace(start_ms=7, end_ms=16), chunks, None, None)
    url = urlsplit(response["url"])
    assert url.netloc == "files.example.test" and url.path.endswith(".wav")
    assert parse_qs(url.query)["X-Amz-Expires"] == ["300"]
    with wave.open(io.BytesIO(objects.client.saved)) as wav:
        assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (16000, 1, 2)
        assert wav.readframes(200) == b"a"*96 + bytes(64) + b"b"*128
    deadline = now() + timedelta(seconds=30)
    result = clip(objects, SimpleNamespace(start_ms=7, end_ms=16), chunks, None, deadline)
    assert result["expiresAt"] <= deadline.replace(tzinfo=timezone.utc)


@pytest.mark.parametrize("path", ["segments", "speakers", "segments/" + str(uuid4()) + "/audio"])
def test_removed_cannot_read_any_route(path):
    app = FastAPI()
    app.include_router(transcripts.router)
    errors.install(app)
    app.dependency_overrides[current_actor] = lambda: Actor(uuid4(), "USER", None)

    async def removed(mid, uid):
        return {"status": "REMOVED"}

    app.state.meetings = SimpleNamespace(participant=removed)
    response = TestClient(app).get(f"/api/v1/transcripts/{uuid4()}/{path}")
    assert response.status_code == 404 and response.json()["code"] == "NOT_FOUND"


@pytest.mark.skipif(not os.getenv("NAM04_TEST_DB_URL") or not os.getenv("NAM04_TEST_S3"),
                    reason="Cần MySQL đã migrate và S3 kiểm thử riêng")
def test_playback_mysql_s3():
    asyncio.run(exercise())


async def exercise():
    engine = create_async_engine(os.environ["NAM04_TEST_DB_URL"])
    sessions = async_sessionmaker(engine)
    mid, uid, sid, label_id = (str(uuid4()) for _ in range(4))
    ids = [str(uuid4()) for _ in range(6)]
    endpoint = os.environ["NAM04_TEST_S3"]
    objects = AudioObjects(Settings(minio_endpoint=endpoint, minio_public_endpoint=endpoint,
                                   minio_audio_bucket="nam04-" + mid))
    objects.client.make_bucket(objects.bucket)
    store = AudioStore(sessions, objects)
    actor = Actor(UUID(uid), "USER", None)
    meeting = UUID(mid)

    async def participant(m, u):
        assert (m, u) == (meeting, actor.user_id)
        return {"status": "LEFT"}

    state = SimpleNamespace(sessions=sessions, audio_store=store, meetings=SimpleNamespace(participant=participant))
    req = SimpleNamespace(app=SimpleNamespace(state=state))
    args = dict(m=mid, u=uid, s=sid, label=label_id, at=now())
    try:
        async with sessions.begin() as db:
            await db.execute(text("""INSERT INTO meeting_contexts
                (meeting_id,meeting_version,team_id,host_id,title,timezone,capture_mode,llm_mode,status,
                 started_at,ended_at,created_at,updated_at)
                 VALUES (:m,1,:u,:u,'Test','UTC','ROOM','EXTERNAL_API','ENDED',:at,:at,:at,:at)"""), args)
            await db.execute(text("""INSERT INTO speaker_labels (id,meeting_id,label,created_at,updated_at)
                VALUES (:label,:m,'SPEAKER_1',:at,:at)"""), args)
            await db.execute(text("""INSERT INTO audio_streams
                (id,meeting_id,user_id,client_session_id,display_name,status,opened_at,closed_at,created_at,updated_at)
                VALUES (:s,:m,:u,:s,'Nam','CLOSED',:at,:at,:at,:at)"""), args)
            for i, value in enumerate((b"a", b"b")):
                await objects.put(str(i), value*3200)
                await db.execute(text("""INSERT INTO audio_chunks
                    (id,stream_id,meeting_id,seq_from,seq_to,start_ms,end_ms,object_key,size_bytes,created_at)
                    VALUES (UUID(),:s,:m,:i,:i,:start,:end,:key,3200,:at)"""),
                    {**args, "i": i, "start": i*100, "end": i*100+100, "key": str(i)})
            # Cùng cuộc họp, cùng thời gian, luồng khác không được lẫn vào WAV.
            other = {**args, "other": str(uuid4())}
            await objects.put("other", b"x"*6400)
            await db.execute(text("""INSERT INTO audio_streams
                (id,meeting_id,user_id,client_session_id,display_name,status,opened_at,closed_at,created_at,updated_at)
                VALUES (:other,:m,:other,:other,'Hà','CLOSED',:at,:at,:at,:at)"""), other)
            await db.execute(text("""INSERT INTO audio_chunks
                (id,stream_id,meeting_id,seq_from,seq_to,start_ms,end_ms,object_key,size_bytes,created_at)
                VALUES (UUID(),:other,:m,0,0,0,200,'other',6400,:at)"""), other)
            for i, segment_id in enumerate(ids):
                await db.execute(text("""INSERT INTO transcript_segments
                    (id,meeting_id,stream_id,source,start_ms,end_ms,speaker_kind,speaker_label,text,confidence,
                     status,duplicate_of_id,created_at,updated_at)
                    VALUES (:id,:m,:s,'LIVE',:start,150,'LABEL','SPEAKER_1','Test',0.69,:status,:dup,:at,:at)"""),
                    {**args, "id": segment_id, "start": 50 if i < 2 else 50+i, "dup": ids[0] if i == 5 else None,
                     "status": "DUPLICATE" if i == 5 else "FINAL"})
        page = await transcripts.list_segments(meeting, req, actor, 0, 1, ["label:SPEAKER_1", "guest:A"])
        assert len(page["segments"]) == 2 and page["nextFromMs"] == 52
        assert all(s["lowConfidence"] for s in page["segments"])
        labels = await transcripts.list_speakers(meeting, req, actor)
        assert labels[0]["segmentCount"] == 5 and len(labels[0]["samples"]) == 3
        for invalid in (UUID(ids[-1]), uuid4()):
            with pytest.raises(errors.BusinessError) as missing:
                await transcripts.segment_audio(meeting, invalid, req, actor)
            assert missing.value.code == "NOT_FOUND" and missing.value.status == 404
        result = await transcripts.segment_audio(meeting, UUID(ids[0]), req, actor)
        async with httpx.AsyncClient() as client:
            response = await client.get(result["url"])
        assert response.status_code == 200
        with wave.open(io.BytesIO(response.content)) as wav:
            assert wav.readframes(2000) == b"a"*1600 + b"b"*1600
        objects.client.put_object(objects.bucket, "playback/1/old.wav", io.BytesIO(b"x"), 1)
        purge_clips(objects)
        assert len(list(objects.client.list_objects(objects.bucket, prefix="playback/", recursive=True))) == 1
        async with sessions.begin() as db:
            await db.execute(text("UPDATE meeting_contexts SET audio_purged_at=:at WHERE meeting_id=:m"), args)
        with pytest.raises(errors.BusinessError) as expired:
            await transcripts.segment_audio(meeting, UUID(ids[0]), req, actor)
        assert expired.value.code == "AUDIO_EXPIRED" and expired.value.status == 410 and expired.value.extra["deletedAt"]
        async with sessions.begin() as db:
            await db.execute(text("UPDATE meeting_contexts SET transcript_purged_at=:at WHERE meeting_id=:m"), args)
        with pytest.raises(errors.BusinessError) as purged:
            await transcripts.list_speakers(meeting, req, actor)
        assert purged.value.code == "TRANSCRIPT_EXPIRED" and purged.value.status == 410
    finally:
        await engine.dispose()
        for item in objects.client.list_objects(objects.bucket, recursive=True):
            objects.client.remove_object(objects.bucket, item.object_name)
        objects.client.remove_bucket(objects.bucket)
