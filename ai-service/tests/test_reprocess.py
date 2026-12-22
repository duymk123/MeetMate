"""NAM-09: kiểm đường đi từ API nội bộ qua worker đến outbox trên MySQL riêng."""
import asyncio
import json
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors
from app.api.reprocess import router
from app.clients.tasks import ExistingTask
from app.config import Settings
from app.live.events import apply_event
from app.security import Actor, ServiceCaller, authenticate
from app.summary.jobs import claim, step
from app.summary.provider import Failure, LlmProvider

DB = os.getenv("NAM09_TEST_DB_URL")
DOCS = Path(__file__).resolve().parents[2] / "docs"
SAMPLE = DOCS / "ai/examples/sprint-3"
SETTINGS = Settings(_env_file=None, llm_internal_model="test", llm_internal_base_url="http://local.test/v1")


def test_only_meeting_service_can_reprocess():
    async def check():
        app = FastAPI()
        errors.install(app)
        app.include_router(router)
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://ai.test") as http:
            url = f"/internal/meetings/{uuid4()}/reprocess"
            body = dict(reextractTasks=True, requestedBy=str(uuid4()))
            assert (await http.post(url, json=body)).status_code == 401
            for caller in (ServiceCaller("meetmate-team-service", "SVC_TEAM"), Actor(uuid4(), "ADMIN", None)):
                app.dependency_overrides[authenticate] = lambda: caller
                assert (await http.post(url, json=body)).status_code == 403
    asyncio.run(check())


@pytest.mark.skipif(not DB, reason="Cần MySQL test đã migrate")
@pytest.mark.parametrize("case", ["again", "summary_only", "task_down", "invalid_output"])
def test_reprocess(case, monkeypatch):
    requests = []

    async def generate(self, system, user, schema):
        if "items" not in schema["properties"]:
            return json.loads((SAMPLE / "expected-summary.json").read_text(encoding="utf8"))
        requests.append(user)
        if len(requests) > 1 and case == "invalid_output":
            raise Failure("LLM_UNAVAILABLE")
        return json.loads((SAMPLE / "expected-extraction.json").read_text(encoding="utf8"))

    monkeypatch.setattr(LlmProvider, "generate", generate)
    asyncio.run(check_job(case, requests))


async def check_job(case, requests):
    engine = create_async_engine(DB, hide_parameters=True)
    sessions = async_sessionmaker(engine)
    app = FastAPI()
    errors.install(app)
    app.include_router(router)
    app.dependency_overrides[authenticate] = lambda: ServiceCaller("meetmate-meeting-service", "SVC_MEETING")
    app.state.sessions = sessions
    existing = AsyncMock(return_value=[ExistingTask(title="Hoàn thiện màn hình biên bản", status="OPEN"),
                                       ExistingTask(title="Cập nhật tài liệu Kafka", status="REJECTED")])
    if case == "task_down":
        existing.side_effect = Failure("EXTRACTION_FAILED", True)
    app.state.tasks = SimpleNamespace(existing=existing)
    event = json.loads((DOCS / "kafka/samples/meeting.ended.json").read_text(encoding="utf8"))
    mid = str(uuid4())
    event.update(meetingId=mid, messageId=str(uuid4()), llmMode="INTERNAL")
    params = dict(m=mid)
    path = f"/internal/meetings/{mid}/reprocess"
    body = dict(requestedBy=event["hostId"], reextractTasks=case != "summary_only")

    async def run(stage):
        job = await claim(sessions, mid)
        assert job["status"] == stage
        await step(app.state, SETTINGS, job)

    try:
        await apply_event(sessions, event)
        rows = json.loads((SAMPLE / "context.json").read_text(encoding="utf8"))["segments"]
        async with sessions.begin() as db:
            await db.execute(text("""UPDATE meeting_contexts SET transcript_expires_at=:expiry WHERE meeting_id=:m"""),
                             dict(m=mid, expiry=datetime.now(timezone.utc).replace(tzinfo=None)+timedelta(days=1)))
            await db.execute(text("UPDATE processing_jobs SET next_attempt_at=NULL WHERE meeting_id=:m"), params)
            await db.execute(text("""INSERT INTO transcript_segments
                (id,meeting_id,source,start_ms,end_ms,speaker_kind,speaker_user_id,text,confidence,created_at,updated_at)
                VALUES (:sid,:m,'LIVE',:ms,:ms+1000,'USER',:uid,:value,1,NOW(),NOW())"""),
                [dict(sid=str(uuid4()), m=mid, ms=s["startMs"], uid=s["speakerUserId"], value=s["text"]) for s in rows])
        for status in ("PENDING", "SUMMARIZING", "EXTRACTING"):
            await run(status)
        existing.assert_not_awaited()
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://ai.test") as http:
            assert (await http.post(path, json=body | {"requestedBy": str(uuid4())})).status_code == 404
            response = await http.post(path, json=body)
            assert response.status_code == 202 and response.json()["reprocessCount"] == 1
            assert (await http.post(path, json=body)).json()["code"] == "PROCESSING_IN_PROGRESS"
            for status in ("PENDING", "SUMMARIZING"):
                await run(status)
            if case != "summary_only":
                await run("EXTRACTING")
            if case == "task_down":
                for _ in range(2):
                    assert not await claim(sessions, mid)
                    async with sessions.begin() as db:
                        await db.execute(text("UPDATE processing_jobs SET next_attempt_at=NULL WHERE meeting_id=:m"), params)
                    await run("EXTRACTING")
            async with sessions() as db:
                events = [json.loads(r.payload) for r in await db.execute(text(
                    "SELECT payload FROM outbox_events WHERE aggregate_id=:m ORDER BY created_at"), params)]
                saved = (await db.execute(text(
                    "SELECT kind,output FROM ai_results WHERE meeting_id=:m AND generation=2"), params)).all()
            actions = [e for e in events if e["eventType"] == "actionitems.extracted"]
            assert actions[0]["replaceSuggested"] is False and len(actions[0]["items"]) == 4
            seq = [e["sequence"] for e in events if "sequence" in e]
            assert seq == list(range(1, len(seq)+1))
            if case == "again":
                assert len(actions) == 2 and actions[1]["generation"] == 2 and actions[1]["replaceSuggested"]
                assert len(actions[1]["items"]) == 2
                assert actions[1]["items"] == json.loads(next(r.output for r in saved if r.kind == "EXTRACTION"))["items"]
                assert "[REJECTED]" in requests[-1] and "[OPEN]" in requests[-1]
                existing.assert_awaited_once_with(mid)
                assert events[-1]["status"] == "COMPLETED"
            elif case == "summary_only":
                existing.assert_not_awaited()
                assert len(actions) == 1 and events[-1]["status"] == "COMPLETED"
            else:
                assert len(actions) == 1 and [r.kind for r in saved] == ["SUMMARY"]
                assert events[-1]["eventType"] == "processing.failed"
                assert events[-1]["reason"] == "EXTRACTION_FAILED" and events[-1]["stage"] == "EXTRACTING"
                assert events[-1]["attempts"] == (3 if case == "task_down" else 1)
            async with sessions.begin() as db:
                await db.execute(text("UPDATE meeting_contexts SET transcript_purged_at=NOW() WHERE meeting_id=:m"), params)
            assert (await http.post(path, json=body)).status_code == 410
            async with sessions.begin() as db:
                await db.execute(text("""UPDATE processing_jobs SET reprocess_count=5
                    WHERE meeting_id=:m"""), params)
                await db.execute(text("UPDATE meeting_contexts SET transcript_purged_at=NULL WHERE meeting_id=:m"), params)
            assert (await http.post(path, json=body)).json()["code"] == "REPROCESS_LIMIT_REACHED"
    finally:
        await engine.dispose()
