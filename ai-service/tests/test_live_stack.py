"""Smoke tùy chọn với DB đã migrate, Kafka, MinIO và model small. Chỉ dùng WAV tổng hợp."""
import asyncio
import io
import json
import os
import struct
import time
import wave
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from urllib.request import urlopen
from uuid import uuid4

import httpx
import jwt
import pytest
from aiokafka import AIOKafkaConsumer, AIOKafkaProducer
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient
from sqlalchemy import text
from starlette.websockets import WebSocketDisconnect

from app import main
from app.clients.service_token import ServiceTokenProvider
from app.live.store import AudioObjects
from app.messaging import topics

SAMPLE = os.getenv("NAM03_TEST_WAV")


@pytest.mark.skipif(not SAMPLE, reason="Cần stack kiểm thử riêng và NAM03_TEST_WAV")
def test_voice_reaches_minio_mysql_and_kafka(monkeypatch):
    from faster_whisper.audio import decode_audio

    settings = main.get_settings()
    if settings.db_url != os.environ.get("NAM03_TEST_DB_URL"):
        pytest.fail("Đặt DB_URL và NAM03_TEST_DB_URL cùng trỏ tới cơ sở dữ liệu kiểm thử riêng")
    meeting, user = uuid4(), uuid4()
    event = json.loads((Path(__file__).resolve().parents[2] / "docs/kafka/samples/meeting.started.json").read_text(encoding="utf-8"))
    event.update(meetingId=str(meeting), hostId=str(user), messageId=str(uuid4()),
                 startedAt=datetime.now(timezone.utc).isoformat())
    event["participants"][0]["userId"] = str(user)
    # Giữ nguyên xác thực JWT và MeetingClient. Chỉ thay khóa công khai và hai máy chủ HTTP.
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    monkeypatch.setattr("app.security._jwk_client", lambda _: SimpleNamespace(
        get_signing_key_from_jwt=lambda _: SimpleNamespace(key=key.public_key())))
    token = jwt.encode(dict(sub=str(user), azp="meetmate-auth-service", iss=settings.keycloak_issuer,
                            aud=settings.meetmate_jwt_audience, iat=int(time.time())-5,
                            exp=int(time.time())+300, realm_access={"roles": ["USER"]}), key, algorithm="RS256")

    async def service_token(self):
        return "test-service"

    async def meeting_response(self, request, **kwargs):
        assert request.method == "GET" and request.headers["Authorization"] == "Bearer test-service"
        path = f"/internal/meetings/{meeting}"
        if request.url.path == path:
            data = {**event, "status": "LIVE"}
        else:
            assert request.url.path == f"{path}/participants/{user}"
            data = dict(meetingId=str(meeting), userId=str(user), teamId=event["teamId"],
                        displayName=event["participants"][0]["displayName"], role="HOST",
                        status="JOINED", meetingStatus="LIVE", consentValid=True, sendsAudio=True)
        return httpx.Response(200, json=data, request=request)

    monkeypatch.setattr(ServiceTokenProvider, "get_token", service_token)
    monkeypatch.setattr(httpx.AsyncClient, "send", meeting_response)
    objects = AudioObjects(settings)
    if not objects.client.bucket_exists(objects.bucket):
        objects.client.make_bucket(objects.bucket)

    async def publish(message):
        producer = AIOKafkaProducer(bootstrap_servers=settings.kafka_bootstrap_servers)
        await producer.start()
        try:
            await producer.send_and_wait(message["eventType"], json.dumps(message).encode(), key=str(meeting).encode())
        finally:
            await producer.stop()
        async with main.SessionLocal() as db:
            for _ in range(100):
                seen = await db.scalar(text("SELECT COUNT(*) FROM processed_events WHERE id=:id"), {"id": message["messageId"]})
                await db.commit()
                if seen:
                    return
                await asyncio.sleep(0.2)
        pytest.fail("Consumer chưa nhận " + message["eventType"])

    async def final():
        consumer = AIOKafkaConsumer(topics.TRANSCRIPT_SEGMENT_FINALIZED, bootstrap_servers=settings.kafka_bootstrap_servers,
                                    auto_offset_reset="earliest", group_id=None)
        await consumer.start()
        try:
            async with asyncio.timeout(90):
                async for record in consumer:
                    if record.key == str(meeting).encode():
                        message = json.loads(record.value)
                        assert message["speakerKey"] == f"user:{user}" and message["text"].strip()
                        break
        finally:
            await consumer.stop()
        async with main.SessionLocal() as db:
            keys = (await db.execute(text("SELECT object_key FROM audio_chunks WHERE meeting_id=:m"), {"m": str(meeting)})).scalars().all()
            assert keys
            assert all(objects.client.stat_object(objects.bucket, key).size > 0 for key in keys)

    pcm = (decode_audio(SAMPLE) * 32767).astype("<i2").tobytes()
    with TestClient(main.app) as client:
        client.portal.call(publish, event)
        with client.websocket_connect(f"/ws/audio?meetingId={meeting}") as ws:
            ws.send_json(dict(type="auth", accessToken=token, clientSessionId=str(uuid4()), resumeFromSeq=0))
            assert ws.receive_json()["type"] == "ready"
            for i in range(0, len(pcm), 6400):
                ws.send_bytes(struct.pack(">Iq", i//6400, i//32) + pcm[i:i+6400])
                time.sleep(0.1)
            assert ws.receive_json()["type"] in ("ack", "partial", "status")
            client.portal.call(final)
            page = client.get(f"/api/v1/transcripts/{meeting}/segments", headers={"Authorization": f"Bearer {token}"})
            assert page.status_code == 200
            line = page.json()["segments"][0]
            assert line["speaker"]["speakerKey"] == f"user:{user}"
            headers = {"Authorization": f"Bearer {token}"}
            base = f"/api/v1/transcripts/{meeting}"
            labels = client.get(base + "/speakers", headers=headers)
            assert labels.status_code == 200 and labels.json() == []
            link = client.get(base + "/segments/" + line["segmentId"] + "/audio", headers=headers)
            assert link.status_code == 200 and link.json()["contentType"] == "audio/wav"
            with urlopen(link.json()["url"], timeout=10) as response:
                with wave.open(io.BytesIO(response.read())) as wav:
                    assert wav.getnframes() == (line["endMs"] - line["startMs"]) * 16
                    assert wav.readframes(wav.getnframes()) == pcm[line["startMs"]*32:line["endMs"]*32]
            for version, topic in enumerate((topics.MEETING_PAUSED, topics.MEETING_RESUMED), 4):
                client.portal.call(publish, dict(eventType=topic, meetingId=str(meeting), meetingVersion=version,
                                   changedBy=str(user), offsetMs=len(pcm)//32 + (version-4)*500,
                                   messageId=str(uuid4()), occurredAt=datetime.now(timezone.utc).isoformat()))
            client.portal.call(publish, dict(eventType=topics.PARTICIPANT_LEFT, meetingId=str(meeting),
                               userId=str(user), reason="REMOVED", meetingStatus="LIVE", messageId=str(uuid4()),
                               occurredAt=datetime.now(timezone.utc).isoformat()))
            with pytest.raises(WebSocketDisconnect) as removed:
                while True:
                    ws.receive_json()
            assert (removed.value.code, removed.value.reason) == (4403, "FORBIDDEN")
