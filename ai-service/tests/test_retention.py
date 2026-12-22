"""NAM-17. Chỉ dùng MySQL thử nghiệm và bucket riêng tạo ngẫu nhiên."""
import asyncio
import io
import json
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from minio.commonconfig import ENABLED, Filter
from minio.lifecycleconfig import Expiration, LifecycleConfig, Rule
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import ai_settings, errors, retention
from app.api import admin_ai, transcripts
from app.config import Settings, get_settings
from app.live.events import apply_event
from app.live.store import AudioObjects
from app.security import Actor, ServiceCaller, authenticate
from app.summary.jobs import transition

DB = os.getenv("NAM17_TEST_DB_URL")
ENDPOINT = os.getenv("NAM17_TEST_MINIO")
PATH = "/api/v1/admin/ai/settings"


def test_wrong_recording_directory():
    objs = SimpleNamespace(bucket="test", client=SimpleNamespace(remove_objects=lambda bucket, items: list(items)))
    with pytest.raises(ValueError):
        retention.remove_audio(objs, str(uuid4()), SimpleNamespace(id=str(uuid4()), object_key="other/file.wav"))


@pytest.mark.skipif(not DB or not ENDPOINT, reason="Cần MySQL đã migrate và MinIO riêng cho NAM-17")
def test_retention_mysql_minio(monkeypatch):
    monkeypatch.setattr(ai_settings, "installed_models", lambda _: ["small"])
    asyncio.run(exercise())


async def exercise():
    settings = Settings(_env_file=None, minio_endpoint=ENDPOINT, minio_audio_bucket="nam17-" + str(uuid4()),
                        llm_api_key="", llm_internal_base_url="", stt_model="small")
    objects = AudioObjects(settings)
    client, bucket = objects.client, objects.bucket
    client.make_bucket(bucket)
    engine = create_async_engine(DB, hide_parameters=True)
    app = FastAPI()
    errors.install(app)
    app.include_router(admin_ai.router)
    app.include_router(admin_ai.internal_router)
    app.include_router(transcripts.router)
    actor = Actor(uuid4(), "ADMIN", None)
    app.dependency_overrides[authenticate] = lambda: actor
    app.dependency_overrides[get_settings] = lambda: settings
    app.state.retention_wakeup = asyncio.Event()
    app.state.audio_store = SimpleNamespace(objects=objects)

    async def participant(mid, uid):
        return {"status": "LEFT"}

    app.state.meetings = SimpleNamespace(participant=participant)
    try:
        async with engine.connect() as conn:
            await conn.begin()
            app.state.sessions = async_sessionmaker(conn, join_transaction_mode="create_savepoint")
            await conn.execute(text("DELETE FROM ai_settings WHERE config_key='global'"))
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as http:
                await check_retention(app, conn, http, objects)
    finally:
        await engine.dispose()
        for item in client.list_objects(bucket, recursive=True):
            client.remove_object(bucket, item.object_name)
        client.remove_bucket(bucket)


async def check_retention(app, conn, http, objects):
    state = app.state
    sessions = state.sessions
    client, bucket = objects.client, objects.bucket
    client.set_bucket_lifecycle(bucket, LifecycleConfig([
        Rule(ENABLED, rule_id="other", rule_filter=Filter(prefix="other/"), expiration=Expiration(days=90))]))
    retention.sync_lifecycle(objects, 7)
    with patch.object(client, "set_bucket_lifecycle", side_effect=AssertionError):
        retention.sync_lifecycle(objects, 7)

    async def save(days, version):
        return await http.put(PATH, json=dict(externalApi=dict(enabled=False), internal=dict(enabled=False),
            stt=dict(model="small"), promptVersions=dict(summary="summary-v1", extraction="extraction-v1"),
            version=version, audioRetentionDays=days))

    async def deadline(mid):
        return (await conn.execute(text("""SELECT audio_expires_at,audio_purged_at
            FROM meeting_contexts WHERE meeting_id=:m"""), {"m": mid})).one()

    def keys():
        return {obj.object_name for obj in client.list_objects(bucket, recursive=True)}

    def put(key):
        client.put_object(bucket, key, io.BytesIO(b"test"), 4)

    async def meeting(age, imported=False, policy=None):
        event = json.loads((Path(__file__).resolve().parents[2] / "docs/kafka/samples/meeting.ended.json")
                           .read_text(encoding="utf8"))
        mid = str(uuid4())
        end = datetime.now(timezone.utc).replace(microsecond=0) - timedelta(days=age)
        event.update(meetingId=mid, messageId=str(uuid4()), endedAt=end.isoformat(),
                     startedAt=(end-timedelta(minutes=2)).isoformat(), captureMode="PER_DEVICE")
        event.pop("audioRetentionDays", None)  # Bản ghi cũ hoặc IMPORT
        if policy is not None:
            event["audioRetentionDays"] = policy
        if imported:
            rid = str(uuid4())
            event.update(captureMode="IMPORT", recordingId=rid, endReason="IMPORTED")
            key = f"recordings/{rid}/audio.wav"
            await conn.execute(text("""INSERT INTO recordings (id,owner_id,team_id,file_name,content_type,format,
                size_bytes,status,object_key,part_size_bytes,total_parts,upload_expires_at,duration_seconds,
                created_at,updated_at) VALUES (:rid,:u,:team,'test.wav','audio/wav','wav',4,'READY',:key,
                8388608,1,NOW()+INTERVAL 1 DAY,120,NOW(),NOW())"""),
                dict(rid=rid, u=event["hostId"], team=event["teamId"], key=key))
            put(key)
        await apply_event(sessions, event)
        return mid, end.replace(tzinfo=None), event

    async def complete(mid):
        async with sessions.begin() as db:
            job = (await db.execute(text("SELECT * FROM processing_jobs WHERE meeting_id=:m FOR UPDATE"),
                                    {"m": mid})).mappings().one()
            await transition(db, job, "COMPLETED")

    assert (await http.get(PATH)).json()["audioRetentionDays"] == 7
    assert (await save(31, 0)).status_code == 400
    mid, end, event = await meeting(4)
    await complete(mid)
    assert (await deadline(mid)).audio_expires_at == end + timedelta(days=7)
    sid, seg = str(uuid4()), str(uuid4())
    key = f"audio/{mid}/{sid}/0.pcm"
    args = dict(m=mid, s=sid, seg=seg, key=key)
    await conn.execute(text("""INSERT INTO audio_streams
        (id,meeting_id,user_id,client_session_id,display_name,opened_at,created_at,updated_at)
        VALUES (:s,:m,UUID(),UUID(),'Test',NOW(),NOW(),NOW())"""), args)
    await conn.execute(text("""INSERT INTO audio_chunks
        (id,stream_id,meeting_id,seq_from,seq_to,start_ms,end_ms,object_key,size_bytes,created_at)
        VALUES (UUID(),:s,:m,0,0,0,10,:key,320,NOW())"""), args)
    await conn.execute(text("""INSERT INTO transcript_segments (id,meeting_id,stream_id,source,start_ms,end_ms,
        speaker_kind,speaker_guest_name,text,confidence,created_at,updated_at)
        VALUES (:seg,:m,:s,'LIVE',0,10,'GUEST','Khách','Thử',1,NOW(),NOW())"""), args)
    client.put_object(bucket, key, io.BytesIO(bytes(320)), 320)
    url = f"/api/v1/transcripts/{mid}/segments"
    assert (await http.get(url + f"/{seg}/audio")).status_code == 200
    assert any(k.startswith(f"playback/{mid}/") for k in keys())
    imported, _, upload = await meeting(0, imported=True)
    recording = f"recordings/{upload['recordingId']}/audio.wav"
    untouched = {f"recordings/{uuid4()}/audio.wav", f"audio/{uuid4()}/live/0.pcm"}
    for item in untouched:
        put(item)
    frozen, frozen_end, _ = await meeting(0, policy=12)
    immediate, _, _ = await meeting(0, policy=0)
    assert (await save(30, 0)).status_code == 200
    assert (await deadline(frozen)).audio_expires_at == frozen_end + timedelta(days=12)
    assert (await deadline(immediate)).audio_expires_at is None
    await complete(immediate)
    assert (await deadline(immediate)).audio_expires_at is not None
    policy_path = "/internal/audio-retention"
    overrides = app.dependency_overrides
    admin = overrides[authenticate]
    assert (await http.get(policy_path)).status_code == 403
    overrides[authenticate] = lambda: ServiceCaller("meetmate-team-service", "SVC_TEAM")
    assert (await http.get(policy_path)).status_code == 403
    overrides[authenticate] = lambda: ServiceCaller("meetmate-meeting-service", "SVC_MEETING")
    assert (await http.get(policy_path)).json() == {"audioRetentionDays": 30}
    overrides[authenticate] = admin
    # Đã đồng ý lưu 12 ngày, admin đổi trong lúc họp. Khởi động lại cũng không thay đổi hạn.
    await retention.reschedule(conn, 7, legacy_only=True)
    assert (await deadline(frozen)).audio_expires_at == frozen_end + timedelta(days=12)
    await retention.reschedule(conn, 30, legacy_only=True)
    assert (await deadline(mid)).audio_expires_at == end + timedelta(days=30)
    assert (await save(1, 0)).status_code == 409
    assert (await save(2, 1)).status_code == 200 and state.retention_wakeup.is_set()
    assert (await deadline(frozen)).audio_expires_at == frozen_end + timedelta(days=2)
    assert (await deadline(mid)).audio_expires_at == end + timedelta(days=2)
    assert (await http.get(url + f"/{seg}/audio")).status_code == 410

    # MinIO trả lỗi riêng một key. Giữ dữ liệu DB để thử lại, đánh dấu lifecycle dự phòng.
    error = SimpleNamespace(code="AccessDenied", name=key)
    remove_audio = retention.remove_audio

    def fail_one(store, meeting_id, row):
        if meeting_id != mid:
            return remove_audio(store, meeting_id, row)
        with patch.object(client, "remove_objects", return_value=iter([error])):
            return remove_audio(store, meeting_id, row)

    with patch.object(retention, "remove_audio", fail_one):
        await retention.purge_due(sessions, objects)
    assert client.get_object_tags(bucket, key)[retention.TAG] == "true"
    assert (await deadline(mid)).audio_purged_at is None
    count = text("SELECT COUNT(*) FROM audio_chunks WHERE meeting_id=:m")
    assert await conn.scalar(count, args) == 1
    assert (await save(30, 2)).status_code == 200
    await apply_event(sessions, event | dict(messageId=str(uuid4())))
    assert (await deadline(mid)).audio_expires_at == end + timedelta(days=2)
    await retention.purge_due(sessions, objects)
    assert keys() == untouched | {recording}
    assert (await deadline(mid)).audio_purged_at and await conn.scalar(count, args) == 0
    assert (await http.get(url)).json()["segments"][0]["audioAvailable"] is False
    assert (await http.get(url + f"/{seg}/audio")).json()["code"] == "AUDIO_EXPIRED"

    # Hạn 0 chờ hoàn tất, kể cả khi có lần chạy dọn xen giữa.
    prior, _, _ = await meeting(1)
    await complete(prior)
    assert (await save(0, 3)).status_code == 200
    assert (await deadline(prior)).audio_expires_at is not None
    assert (await deadline(imported)).audio_expires_at is None
    await retention.purge_due(sessions, objects)
    assert recording in keys()
    assert (await deadline(prior)).audio_purged_at
    await complete(imported)
    assert (await deadline(imported)).audio_expires_at is not None
    # Khởi động lại sau khi job commit nhưng trước khi tiến trình nhận tín hiệu dọn.
    synced = asyncio.Event()
    original = retention.sync_lifecycle
    loop = asyncio.get_running_loop()

    def notify(store, days):
        original(store, days)
        loop.call_soon_threadsafe(synced.set)

    with patch.object(retention, "sync_lifecycle", notify):
        worker = asyncio.create_task(retention.run_retention(sessions, objects, state.retention_wakeup))
        try:
            await asyncio.wait_for(synced.wait(), timeout=5)
        finally:
            worker.cancel()
            await asyncio.gather(worker, return_exceptions=True)
    assert (await deadline(imported)).audio_purged_at and keys() == untouched
    await retention.purge_due(sessions, objects)
    rules = {r.rule_id: r for r in client.get_bucket_lifecycle(bucket).rules}
    assert rules["other"].expiration.days == 90
    assert rules[retention.RULE_ID].expiration.days == 1
    assert rules[retention.RULE_ID].rule_filter.tag.key == retention.TAG
