"""NAM-14. Chỉ dùng tiếng tổng hợp, MySQL riêng và bucket MinIO tạo cho từng lần kiểm thử."""
import asyncio
import io
import json
import os
import wave
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors, recordings
from app.api import recordings as api
from app.config import Settings
from app.live.store import AudioObjects
from app.security import Actor, ServiceCaller, authenticate

BASE = "/api/v1/recordings/uploads"
DB = os.getenv("NAM14_TEST_DB_URL")
ENDPOINT = os.getenv("NAM14_TEST_MINIO")


def wav(samples=16000):
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as f:
        f.setparams((1, 2, 16000, 0, "NONE", "NONE"))
        f.writeframes(b"\0\0" * samples)
    return buffer.getvalue()


def setup():
    app = FastAPI()
    errors.install(app)
    app.include_router(api.router)
    actor = Actor(uuid4(), "USER", None)
    app.dependency_overrides[authenticate] = lambda: actor
    app.state.meetings = SimpleNamespace(tokens=SimpleNamespace(get_token=AsyncMock(return_value="test")))
    return app, actor


@pytest.mark.parametrize("ext,fmt,codec", [
    ("mp3", "mp3", "libmp3lame"), ("m4a", "ipod", "aac"), ("webm", "webm", "libopus"),
])
def test_compressed_audio(ext, fmt, codec):
    import av
    import numpy as np

    source = io.BytesIO()
    with av.open(source, mode="w", format=fmt) as container:
        audio = container.add_stream(codec, rate=48000)
        audio.layout = "mono"
        frame = av.AudioFrame.from_ndarray(np.zeros((1, 24000), dtype=np.int16), format="s16", layout="mono")
        frame.sample_rate = 48000
        for packet in audio.encode(frame) + audio.encode(None):
            container.mux(packet)
    source.seek(0)
    assert recordings.inspect_audio(source, ext) == 1


def test_validate_audio(monkeypatch):
    assert recordings.inspect_audio(io.BytesIO(wav()), "wav") == 1
    monkeypatch.setattr(recordings, "MAX_SECONDS", 1)
    for data, fmt, reason in [(wav(16001), "wav", "TOO_LONG"), (b"bad", "wav", "UNREADABLE"),
                              (wav(), "mp3", "UNSUPPORTED_FORMAT")]:
        with pytest.raises(errors.BusinessError) as exc:
            recordings.inspect_audio(io.BytesIO(data), fmt)
        assert exc.value.extra["reason"] == reason


@pytest.mark.parametrize("name,size,reason", [
    ("a.mp4", 1, "UNSUPPORTED_FORMAT"), ("a.wav", 524288001, "TOO_LARGE"), ("a.wav", 0, "UNREADABLE"),
])
def test_bad_request(name, size, reason):
    app, _ = setup()
    response = TestClient(app).post(BASE, json=dict(fileName=name, sizeBytes=size, teamId=str(uuid4()),
                                                    contentType="audio/wav"))
    assert response.status_code == 400 and response.json()["reason"] == reason


def test_team_and_internal_access():
    app, actor = setup()
    client = TestClient(app)
    app.state.teams = SimpleNamespace(get=AsyncMock(return_value=httpx.Response(404)))
    response = client.post(BASE, json=dict(fileName="test.wav", sizeBytes=48, teamId=str(uuid4()),
                                           contentType="audio/wav"))
    assert response.status_code == 404
    assert client.get(f"/internal/recordings/{uuid4()}?userId={actor.user_id}").status_code == 403


@pytest.mark.skipif(not DB or not ENDPOINT, reason="Cần NAM14_TEST_DB_URL và NAM14_TEST_MINIO riêng")
def test_upload_minio_mysql():
    asyncio.run(exercise())


async def exercise():
    app, actor = setup()
    engine = create_async_engine(DB, hide_parameters=True)
    sessions = app.state.sessions = async_sessionmaker(engine)
    objects = AudioObjects(Settings(minio_endpoint=ENDPOINT, minio_audio_bucket="nam14-" + str(uuid4())))
    store = app.state.recordings = recordings.RecordingStore(objects)
    store.client.make_bucket(store.bucket)
    team = str(uuid4())
    app.state.teams = SimpleNamespace(get=AsyncMock(return_value=httpx.Response(
        200, request=httpx.Request("GET", "http://team.test"), json=dict(teamId=team, userId=str(actor.user_id)))))
    try:
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://ai.test") as http:
            async def create(size):
                response = await http.post(BASE, json=dict(teamId=team, fileName="test.WAV",
                                                           contentType="audio/wav", sizeBytes=size))
                assert response.status_code == 201
                return BASE + "/" + response.json()["uploadId"]

            async def part(url, i, data):
                return await http.put(f"{url}/parts/{i}", content=data,
                                      headers={"Content-Type": "application/octet-stream"})

            n = recordings.PART_SIZE
            data = wav(n // 2)
            url = await create(len(data))
            assert (await part(url, 1, b"bad")).status_code == 400
            assert (await part(url, 2, data[n:])).status_code == 204
            assert (await http.get(url)).json()["receivedParts"] == [2]
            assert (await http.post(url + "/complete")).json()["missingParts"] == [1]
            app.dependency_overrides[authenticate] = lambda: Actor(uuid4(), "USER", None)
            assert (await http.get(url)).status_code == 404
            app.dependency_overrides[authenticate] = lambda: actor
            assert (await part(url, 1, bytes(n))).status_code == 204
            assert (await part(url, 1, data[:n])).headers["etag"]
            response = await http.post(url + "/complete")
            assert response.status_code == 200
            recording = response.json()
            assert recording["status"] == "READY" and recording["durationSeconds"] == 263
            assert (await http.post(url + "/complete")).json() == recording
            assert (await part(url, 2, data[n:])).status_code == 409
            internal = "/internal/recordings/" + recording["recordingId"]
            app.dependency_overrides[authenticate] = lambda: ServiceCaller("meetmate-meeting-service", "SVC_MEETING")
            assert (await http.get(internal, params=dict(userId=str(uuid4())))).status_code == 404
            assert (await http.get(internal, params=dict(userId=str(actor.user_id)))).json() == recording
            app.dependency_overrides[authenticate] = lambda: actor
            await check_transcription(app, objects, recording)
            broken = await create(3)
            await part(broken, 1, b"bad")
            assert (await http.post(broken + "/complete")).json()["reason"] == "UNREADABLE"
            assert (await http.get(broken)).json()["status"] == "FAILED"
            stale = await create(3)
            await part(stale, 1, b"bad")
            async with sessions.begin() as db:
                await db.execute(text("UPDATE recordings SET upload_expires_at=UTC_TIMESTAMP() WHERE id=:id"),
                                 dict(id=stale.split("/")[-1]))
            assert (await http.get(stale)).status_code == 410
            await api.expire_uploads(app.state)
            assert (await http.get(stale)).json()["code"] == "UPLOAD_EXPIRED"
            assert len(list(store.client.list_objects(store.bucket, recursive=True))) == 1
    finally:
        await engine.dispose()
        for item in store.client.list_objects(store.bucket, recursive=True):
            store.client.remove_object(store.bucket, item.object_name)
        store.client.remove_bucket(store.bucket)


async def check_transcription(app, objects, recording):
    from app.live.events import apply_event
    from app.live.speech import WordGroup
    from app.summary.jobs import claim, step

    event = json.loads((Path(__file__).resolve().parents[2] / "docs/kafka/samples/meeting.ended.json")
                       .read_text(encoding="utf8"))
    mid = str(uuid4())
    event.update(meetingId=mid, messageId=str(uuid4()), hostId=recording["ownerId"], teamId=recording["teamId"],
                 captureMode="IMPORT", recordingId=recording["recordingId"], endReason="IMPORTED")
    sessions = app.state.sessions
    await apply_event(sessions, event)
    starts, speakers = [], []

    def recognize(chunks, voices, partial):
        chunk, = chunks
        assert not partial and 0 < len(chunk.pcm) <= 60 * 32000
        starts.append(chunk.start)
        speakers.append(voices)
        return [WordGroup(chunk.start, chunk.start + 1000, "Kiểm thử", 0.98, 0)]

    app.state.audio_store = SimpleNamespace(objects=objects)
    app.state.speech = SimpleNamespace(slot=asyncio.Lock(), recognize=recognize)
    for stage in ("PENDING", "TRANSCRIBING"):
        async with sessions.begin() as db:
            await db.execute(text("UPDATE processing_jobs SET next_attempt_at=NULL WHERE meeting_id=:m"), {"m": mid})
        job = await claim(sessions, mid)
        assert job["status"] == stage
        await step(app.state, Settings(), job)
    assert starts == [0, 60000, 120000, 180000, 240000]
    assert speakers[0].allow_silence and len(set(speakers)) == 1
    async with sessions() as db:
        segments = (await db.execute(text("""SELECT start_ms,speaker_label FROM transcript_segments
            WHERE meeting_id=:m AND source='IMPORT' ORDER BY start_ms"""), {"m": mid})).all()
        assert [s.start_ms for s in segments] == starts
        assert segments[0].speaker_label and len({s.speaker_label for s in segments}) == 1
        assert await db.scalar(text("SELECT status FROM recordings WHERE meeting_id=:m"), {"m": mid}) == "USED"
