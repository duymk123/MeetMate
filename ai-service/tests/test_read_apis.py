"""UC-TEAM-07, UC-SUM-01/02. Không gọi LLM hoặc dùng dữ liệu cuộc họp thật."""
import asyncio
import os
from datetime import datetime, timezone
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors
from app.ai_settings import defaults
from app.api import modes, transcripts
from app.config import Settings, get_settings
from app.security import Actor, ServiceCaller, authenticate

PUBLIC = "/api/v1/ai/llm-modes"
INTERNAL = "/internal/llm-modes"
USER = Actor(uuid4(), "USER", None)
TEAM = ServiceCaller("meetmate-team-service", "SVC_TEAM")
DB = os.getenv("AI_API_TEST_DB_URL")


def make_app():
    app = FastAPI()
    errors.install(app)
    app.include_router(modes.router)
    app.include_router(transcripts.router)
    app.state.meetings = SimpleNamespace(participant=AsyncMock(return_value={"status": "INVITED"}))
    return app


def processing(mid):
    return f"/api/v1/transcripts/{mid}/processing"


def test_auth_before_database():
    app = make_app()
    client = TestClient(app)
    for path in (PUBLIC, INTERNAL, processing(uuid4())):
        assert client.get(path).status_code == 401
    app.dependency_overrides[authenticate] = lambda: TEAM
    for path in (PUBLIC, processing(uuid4())):
        assert client.get(path).status_code == 403
    app.dependency_overrides[authenticate] = lambda: ServiceCaller("meetmate-meeting-service", "SVC_MEETING")
    assert client.get(INTERNAL).status_code == 403
    app.dependency_overrides[authenticate] = lambda: USER
    assert client.get(INTERNAL).status_code == 403
    app.state.meetings.participant.assert_not_called()


def test_processing_checks_viewer_before_job():
    app = make_app()
    app.dependency_overrides[authenticate] = lambda: USER
    mid = uuid4()
    app.state.meetings.participant.return_value = {"status": "REMOVED"}
    client = TestClient(app)
    denied = client.get(processing(mid))
    assert denied.status_code == 404 and denied.json()["code"] == "NOT_FOUND"
    app.state.meetings.participant.assert_awaited_once_with(mid, USER.user_id)
    app.state.meetings.participant.side_effect = httpx.ConnectError("test")
    assert client.get(processing(mid)).status_code == 503


def test_modes_before_admin_setup():
    settings = Settings(_env_file=None, llm_provider="groq", llm_model="test", llm_api_key="",
                        llm_internal_base_url="http://local.test/v1", llm_internal_model="test")
    assert modes.availability("EXTERNAL_API", defaults(settings)) == dict(mode="EXTERNAL_API", enabled=False, healthy=False)
    assert modes.availability("INTERNAL", defaults(settings)) == dict(mode="INTERNAL", enabled=True, healthy=False)
    settings.llm_api_key = "test"
    assert modes.availability("EXTERNAL_API", defaults(settings))["enabled"]


@pytest.mark.parametrize("last,healthy", [
    (None, False), ('{"mode":"INTERNAL","ok":true}', True), ({"mode": "INTERNAL", "ok": False}, False),
    ({"mode": "EXTERNAL_API", "ok": True}, False), ({"mode": "INTERNAL", "ok": "false"}, False),
])
def test_last_test_independent_of_enabled(last, healthy):
    config = dict(internal_enabled=1, internal_last_test=last)
    assert modes.availability("INTERNAL", config) == dict(mode="INTERNAL", enabled=True, healthy=healthy)


@pytest.mark.skipif(not DB, reason="Cần MySQL riêng đã migrate qua AI_API_TEST_DB_URL")
def test_read_apis_mysql():
    asyncio.run(exercise())


async def exercise():
    engine = create_async_engine(DB, hide_parameters=True)
    app = make_app()
    app.dependency_overrides[get_settings] = lambda: Settings(
        _env_file=None, llm_provider="groq", llm_model="test", llm_api_key="test",
        llm_internal_base_url="", llm_internal_model="")
    try:
        # Một giao dịch ngoài để hoàn tác cả dữ liệu mẫu và cấu hình sau test.
        async with engine.connect() as conn:
            await conn.begin()
            app.state.sessions = async_sessionmaker(conn, join_transaction_mode="create_savepoint")
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                await check_modes(app, client, conn)
                await check_progress(app, client, conn)
    finally:
        await engine.dispose()


async def check_modes(app, client, conn):
    app.dependency_overrides[authenticate] = lambda: USER
    await conn.execute(text("DELETE FROM ai_settings WHERE config_key='global'"))
    assert (await client.get(PUBLIC)).json() == [
        dict(mode="EXTERNAL_API", enabled=True, healthy=False),
        dict(mode="INTERNAL", enabled=False, healthy=False),
    ]
    await conn.execute(text("""INSERT INTO ai_settings
        (config_key,external_enabled,internal_enabled,internal_base_url,internal_model,internal_last_test,
         stt_model,summary_prompt_version,extraction_prompt_version,created_at,updated_at)
        VALUES ('global',FALSE,TRUE,'http://private.test/v1','private',
          JSON_OBJECT('mode','INTERNAL','ok',true,'testedAt','2026-01-01T00:00:00Z'),
          'small','v1','v1',NOW(),NOW())"""))
    expected = [dict(mode="EXTERNAL_API", enabled=False, healthy=False),
                dict(mode="INTERNAL", enabled=True, healthy=True)]
    assert (await client.get(PUBLIC)).json() == expected
    app.dependency_overrides[authenticate] = lambda: TEAM
    assert (await client.get(INTERNAL)).json() == expected


async def check_progress(app, client, conn):
    app.dependency_overrides[authenticate] = lambda: USER
    mid = str(uuid4())
    path = processing(mid)
    assert (await client.get(path)).status_code == 404
    args = dict(m=mid, user=str(USER.user_id), team=str(uuid4()), job=str(uuid4()))
    await conn.execute(text("""INSERT INTO meeting_contexts
        (meeting_id,meeting_version,team_id,host_id,title,timezone,capture_mode,llm_mode,status,
         started_at,ended_at,created_at,updated_at)
        VALUES (:m,1,:team,:user,'Test','Asia/Ho_Chi_Minh','ROOM','INTERNAL','ENDED',NOW(),NOW(),NOW(),NOW())"""), args)
    await conn.execute(text("""INSERT INTO processing_jobs
        (id,meeting_id,attempt,reprocess_count,transcription_progress,llm_mode,created_at,updated_at)
        VALUES (:job,:m,2,1,0.375,'INTERNAL',NOW(),'2026-01-01 01:02:03')"""), args)
    for status in ("PENDING", "TRANSCRIBING", "SUMMARIZING", "EXTRACTING", "COMPLETED", "FAILED"):
        reason = "EXTRACTION_FAILED" if status == "FAILED" else None
        await conn.execute(text("UPDATE processing_jobs SET status=:s,failure_reason=:reason WHERE id=:job"),
                           dict(s=status, reason=reason, job=args["job"]))
        result = await client.get(path)
        assert result.status_code == 200
        body = result.json()
        assert datetime.fromisoformat(body.pop("updatedAt").replace("Z", "+00:00")) == datetime(
            2026, 1, 1, 1, 2, 3, tzinfo=timezone.utc)
        assert body == dict(meetingId=mid, status=status, attempt=2, reprocessCount=1, failureReason=reason,
                            transcriptionProgress=0.375 if status == "TRANSCRIBING" else None)
