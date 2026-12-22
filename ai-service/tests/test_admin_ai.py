"""NAM-16. Dữ liệu thử riêng, không gửi yêu cầu ra nhà cung cấp thật."""
import asyncio
import json
import os
from unittest.mock import patch
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import ai_settings, errors
from app.api import admin_ai, modes
from app.config import Settings, get_settings
from app.security import Actor, ServiceCaller, authenticate
from app.summary.provider import Failure

PATH = "/api/v1/admin/ai/settings"
PUBLIC = "/api/v1/ai/llm-modes"
INTERNAL = "/internal/llm-modes"
DB = os.getenv("NAM16_TEST_DB_URL")
ADMIN = Actor(uuid4(), "ADMIN", None)
USER = Actor(uuid4(), "USER", None)
TEAM = ServiceCaller("meetmate-team-service", "SVC_TEAM")
SETTINGS = Settings(_env_file=None, stt_model="small", llm_api_key="local-fixture-only",
                    llm_provider="groq", llm_model="external-a", llm_internal_base_url="", llm_internal_model="")
BODY = dict(externalApi=dict(enabled=True, provider="groq", model="external-b"),
            internal=dict(enabled=True, model="internal-b", baseUrl="http://model.test/v1"),
            stt=dict(model="tiny"), promptVersions=dict(summary="summary-v1", extraction="extraction-v1"),
            audioRetentionDays=5, version=0)


def make_app():
    app = FastAPI()
    errors.install(app)
    app.include_router(admin_ai.router)
    app.include_router(modes.router)
    app.dependency_overrides[get_settings] = lambda: SETTINGS
    return app


def test_auth_and_read_only_fields():
    app = make_app()
    client = TestClient(app)
    for actor, status in ((None, 401), (USER, 403), (TEAM, 403)):
        if actor:
            app.dependency_overrides[authenticate] = lambda: actor
        assert client.get(PATH).status_code == status
        assert client.put(PATH, json=BODY).status_code == status
        assert client.post(PATH + "/test", json={"mode": "INTERNAL"}).status_code == status
    assert client.get(PUBLIC).status_code == 403
    app.dependency_overrides[authenticate] = lambda: ADMIN
    assert client.get(INTERNAL).status_code == 403
    assert client.post(PATH + "/test", json={"mode": "OTHER"}).status_code == 400
    for fields in ({"audioRetentionDays": 31}, {"externalApi": {"enabled": False, "provider": "a" * 31}}, {"version": -1}, {"updatedBy": str(uuid4())},
                   {"externalApi": {"enabled": True, "apiKey": "forbidden-value"}}):
        response = client.put(PATH, json=BODY | fields)
        assert response.status_code == 400 and "forbidden-value" not in response.text


@pytest.mark.parametrize("url", ["file:///tmp/file", "http://user:secret@example.test", "http://169.254.169.254",
                                "https://host/v1?token=secret", "http://[::]", "https://host:99999"])
def test_invalid_base_url(url):
    assert ai_settings.internal_url(url) is None


def test_probe_without_credentials_and_invalid_output():
    settings = SETTINGS.model_copy(update={"llm_api_key": ""})
    result = asyncio.run(ai_settings.probe("EXTERNAL_API", ai_settings.defaults(settings), settings))
    assert result["ok"] is False and result["mode"] == "EXTERNAL_API"
    with patch("app.summary.provider.LlmProvider.generate", side_effect=TimeoutError):
        result = asyncio.run(ai_settings.probe("EXTERNAL_API", ai_settings.defaults(SETTINGS), SETTINGS))
        assert result["errorCode"] == "TIMEOUT"


def test_internal_http_probe():
    async def exercise_probe():
        calls = []

        async def respond(reader, writer):
            headers = await reader.readuntil(b"\r\n\r\n")
            length = next(int(line.split(b":")[1]) for line in headers.lower().splitlines()
                          if line.startswith(b"content-length:"))
            calls.append((headers, json.loads(await reader.readexactly(length))))
            content = json.dumps({"choices": [{"message": {"content": '{"ok": true}'}}]}).encode()
            writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n" + content)
            await writer.drain()
            writer.close()
            await writer.wait_closed()

        async with await asyncio.start_server(respond, "127.0.0.1", 0) as server:
            port = server.sockets[0].getsockname()[1]
            config = ai_settings.defaults(SETTINGS) | dict(internal_model="local",
                                                         internal_base_url=f"http://127.0.0.1:{port}/v1")
            assert (await ai_settings.probe("INTERNAL", config, SETTINGS))["ok"]
        [(headers, body)] = calls
        assert headers.startswith(b"POST /v1/chat/completions ")
        assert b"authorization:" not in headers.lower()
        assert body["model"] == "local" and SETTINGS.llm_api_key not in str(body)
        assert body["messages"][-1]["content"] == 'Trả về {"ok":true}'

    asyncio.run(exercise_probe())


def test_stt_reload_between_jobs():
    from app.live.speech import SpeechEngine
    from app.live.store import Chunk
    engine = SpeechEngine(SETTINGS)
    with patch("faster_whisper.WhisperModel") as whisper:
        whisper.return_value.transcribe.return_value = ([], None)
        for model in ("small", "tiny", "tiny"):
            engine.recognize([Chunk("", 0, 100, bytes(3200))], None, False, model)
        assert [call.args[0] for call in whisper.call_args_list] == ["small", "tiny"]


@pytest.mark.skipif(not DB, reason="Cần NAM16_TEST_DB_URL riêng đã migrate")
def test_admin_mysql(monkeypatch):
    monkeypatch.setattr(ai_settings, "installed_models", lambda _: ["tiny", "small"])
    asyncio.run(exercise())


async def exercise():
    engine = create_async_engine(DB, hide_parameters=True)
    app = make_app()
    app.dependency_overrides[authenticate] = lambda: ADMIN
    try:
        async with engine.connect() as conn:
            await conn.begin()
            app.state.sessions = async_sessionmaker(conn, join_transaction_mode="create_savepoint")
            await conn.execute(text("DELETE FROM ai_settings WHERE config_key='global'"))
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as http:
                await exercise_settings(http, conn, app)
    finally:
        await engine.dispose()


async def exercise_settings(http, conn, app):
    initial = (await http.get(PATH)).json()
    assert initial["version"] == 0 and initial["audioRetentionDays"] == 7
    assert initial["externalApi"]["apiKeyConfigured"] and SETTINGS.llm_api_key not in json.dumps(initial)
    assert initial["stt"]["installedModels"] == ["tiny", "small"]
    assert set(initial["promptVersions"]["available"]) == {"summary-v1", "extraction-v1"}
    assert (await http.get(PUBLIC)).json()[0] == dict(mode="EXTERNAL_API", enabled=True, healthy=False)
    for fields, code in [
        (dict(stt=dict(model="missing")), "STT_MODEL_NOT_INSTALLED"),
        (dict(promptVersions=dict(summary="extraction-v1", extraction="extraction-v1")), "PROMPT_VERSION_NOT_FOUND"),
        (dict(internal=dict(enabled=True, baseUrl="http://localhost/?key=a")), "VALIDATION_ERROR"),
    ]:
        error = await http.put(PATH, json=BODY | fields)
        assert error.status_code == 400 and error.json()["code"] == code

    probes = []

    async def generate(provider, system, user, schema):
        probes.append((provider.model, system, user))
        if provider.model == "internal-b":
            raise Failure("LLM_UNAVAILABLE")
        return {"ok": True}

    with patch("app.summary.provider.LlmProvider.generate", generate):
        check = await http.post(PATH + "/test", json=dict(mode="EXTERNAL_API"))
        assert check.json()["ok"] and probes[0][0] == "external-a"
        assert (await http.get(PATH)).json() == initial
        failed = await http.put(PATH, json=BODY)
        assert failed.status_code == 409 and failed.json()["code"] == "LLM_TEST_FAILED"
        assert [t["ok"] for t in failed.json()["testResults"]] == [True, False]
        assert (await http.get(PATH)).json() == initial
        before = await conn.scalar(text("SELECT UTC_TIMESTAMP(6)"))
        response = await http.put(PATH, json=BODY | dict(confirmDespiteTestFailure=True))
        assert response.status_code == 200
        saved = response.json()
        assert saved["version"] == 1 and saved["updatedBy"] == str(ADMIN.user_id)
        assert saved["audioRetentionDays"] == 5 and saved["stt"]["model"] == "tiny"
        assert saved["externalApi"]["lastTest"]["ok"] and not saved["internal"]["lastTest"]["ok"]
        assert (await http.get(PATH)).json() == saved
        assert (await http.put(PATH, json=BODY)).json()["code"] == "CONCURRENT_UPDATE"
        assert len(probes) == 5 and SETTINGS.llm_api_key not in str(probes)
        expected = [dict(mode="EXTERNAL_API", enabled=True, healthy=True),
                    dict(mode="INTERNAL", enabled=True, healthy=False)]
        app.dependency_overrides[authenticate] = lambda: USER
        assert (await http.get(PUBLIC)).json() == expected
        app.dependency_overrides[authenticate] = lambda: TEAM
        assert (await http.get(INTERNAL)).json() == expected
        app.dependency_overrides[authenticate] = lambda: ADMIN
        after = await conn.scalar(text("SELECT UTC_TIMESTAMP(6)"))
        disabled = BODY | dict(version=1, externalApi=dict(enabled=False), internal=dict(enabled=False))
        assert (await http.put(PATH, json=disabled)).json()["version"] == 2
        assert len(probes) == 5
        assert (await ai_settings.for_job(conn, before))["external_model"] == "external-a"
        assert (await ai_settings.for_job(conn, after))["external_model"] == "external-b"
        assert not (await ai_settings.for_job(conn, None))["external_enabled"]

    logs = (await conn.execute(text("""SELECT action,details FROM admin_audit_logs WHERE admin_id=:admin
        ORDER BY created_at"""), dict(admin=str(ADMIN.user_id)))).all()
    assert [row.action for row in logs] == ["LLM_TESTED", "SETTINGS_UPDATED", "SETTINGS_UPDATED"]
    assert all(SETTINGS.llm_api_key not in row.details for row in logs)
    assert json.loads(logs[-1].details)["before"]["stt_model"] == "tiny"
