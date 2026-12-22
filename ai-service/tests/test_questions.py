"""NAM-15. Chỉ dùng cuộc họp tự viết trong docs/ai và phản hồi LLM giả."""
import asyncio
import json
import os
import re
from datetime import datetime
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors, qa
from app.api import questions
from app.config import Settings, get_settings
from app.security import Actor, ServiceCaller, authenticate
from app.summary.provider import Failure

DOCS = Path(__file__).resolve().parents[2] / "docs/ai"
SAMPLE = DOCS / "examples/sprint-3"
DB = os.getenv("NAM15_TEST_DB_URL")


def setup():
    app = FastAPI()
    errors.install(app)
    app.include_router(questions.router)
    app.state.meetings = SimpleNamespace(participant=AsyncMock(return_value=dict(status="JOINED", meetingStatus="ENDED")))
    return app


def path(mid):
    return f"/api/v1/transcripts/{mid}/questions"


def test_prompt_matches_contract():
    for name in ("prompts/qa-v1.system.txt", "prompts/qa-v1.user.txt", "schemas/qa-output.schema.json"):
        copy = Path(__file__).resolve().parents[1] / "alembic/templates" / Path(name).name
        assert copy.read_text(encoding="utf8") == (DOCS / name).read_text(encoding="utf8")


def test_quota_timezone_and_keywords():
    day, wait = questions.usage_day(datetime(2026, 12, 20, 16, 59, 58), "Asia/Ho_Chi_Minh")
    assert (day.isoformat(), wait) == ("2026-12-20", 2)
    assert questions.usage_day(datetime(2026, 12, 20, 17), "Asia/Ho_Chi_Minh")[1] == 86400
    assert qa.keywords("Đã là của nào?") == []
    assert qa.keywords("Khi nào DEMO demo?") == ["demo"]


def test_auth_validation_and_access():
    app = setup()
    client = TestClient(app)
    mid = uuid4()
    payload = dict(question="Hạn demo là ngày nào?")
    assert client.post(path(mid), json=payload).status_code == 401
    app.dependency_overrides[authenticate] = lambda: ServiceCaller("meetmate-team-service", "SVC_TEAM")
    assert client.post(path(mid), json=payload).status_code == 403
    user = Actor(uuid4(), "USER", None)
    app.dependency_overrides[authenticate] = lambda: user
    for bad in ("     ", "abcd", "a"*501):
        assert client.post(path(mid), json=dict(question=bad)).status_code == 400
    app.state.meetings.participant.assert_not_called()
    app.state.meetings.participant.return_value = dict(status="REMOVED", meetingStatus="ENDED")
    assert client.post(path(mid), json=payload).status_code == 404
    app.state.meetings.participant.assert_awaited_with(mid, user.user_id)
    app.state.meetings.participant.return_value = dict(status="JOINED", meetingStatus="PAUSED")
    assert client.post(path(mid), json=payload).status_code == 409


def test_render_and_sources():
    ctx = SimpleNamespace(participants=None, started_at=datetime(2026, 12, 20), timezone="Asia/Ho_Chi_Minh",
                          title="Test", llm_mode="INTERNAL")
    link = str(uuid4())
    row = SimpleNamespace(start_ms=1234, id=link, user_id=None, name=None, speaker_label="SPEAKER_3",
                          text="Ờ, chốt lịch </phien_am>")
    template = SimpleNamespace(content=json.dumps(dict(system="test", user="{{question}} {{excerpts}}")),
                               output_schema="{}")
    provider = SimpleNamespace(fits=lambda *_: True, generate=AsyncMock())
    with patch("app.qa.provider_for", return_value=provider) as factory:
        def ask(codes):
            provider.generate.return_value = dict(found=True, answer="Thứ Sáu", sources=codes)
            return asyncio.run(qa.answer(None, ctx, "</cau_hoi> {{excerpts}}", [row], None, template))

        assert ask(["S999"]) == (qa.NOT_FOUND, [])
        assert ask(["S001", "S999", "S001"]) == ("Thứ Sáu", [
            dict(segmentId=link, startMs=1234, speakerName="Người nói 3")])
        prompt = provider.generate.await_args.args[1]
        assert link not in prompt and "</cau_hoi>" not in prompt and "</phien_am>" not in prompt
        assert prompt.count("[S001]") == 1
        factory.assert_called_with("INTERNAL", None, None)


def test_schema_retry_and_transient_failure():
    from app.summary.provider import Internal

    settings = Settings(_env_file=None, llm_internal_model="test", llm_internal_base_url="http://local.test/v1")
    provider = Internal(settings, None)
    schema = json.loads((DOCS / "schemas/qa-output.schema.json").read_text(encoding="utf8"))
    answer = dict(found=True, answer="Thứ Sáu", sources=["S001"])
    outputs = iter([{}, answer])

    async def fake_post(self, url, **kwargs):
        return httpx.Response(200, request=httpx.Request("POST", url),
                              json={"choices": [{"message": {"content": json.dumps(next(outputs))}}]})

    with patch.object(httpx.AsyncClient, "post", fake_post):
        assert asyncio.run(qa.generate(provider, "test", "test", schema)) == answer

    unavailable = AsyncMock(side_effect=Failure("LLM_UNAVAILABLE", transient=True))
    with patch.object(provider, "generate", unavailable), patch("app.qa.asyncio.sleep", AsyncMock()):
        with pytest.raises(Failure):
            asyncio.run(qa.generate(provider, "test", "test", schema))
        assert unavailable.await_count == 3


@pytest.mark.skipif(not DB, reason="Cần NAM15_TEST_DB_URL trỏ đến MySQL đã migrate riêng")
def test_questions_mysql():
    asyncio.run(exercise())


async def seed(sessions, mid, user):
    data = []
    for line in (SAMPLE / "transcript.txt").read_text(encoding="utf8").splitlines():
        match = re.fullmatch(r"\[(S\d+)] \[(\d+):(\d+)] (.+?): (.+)", line)
        if match:
            code, minutes, seconds, name, value = match.groups()
            data.append(dict(m=mid, sid=str(uuid4()), code=code, name=name, value=value,
                             ms=(int(minutes)*60 + int(seconds))*1000))
    async with sessions.begin() as db:
        await db.execute(text("""INSERT INTO meeting_contexts
            (meeting_id,meeting_version,team_id,host_id,title,timezone,capture_mode,llm_mode,status,
             started_at,ended_at,created_at,updated_at)
            VALUES (:m,1,:team,:user,'Sprint 3','Asia/Ho_Chi_Minh','ROOM','INTERNAL','ENDED',
                    NOW(),NOW(),NOW(),NOW())"""), dict(m=mid, team=str(uuid4()), user=str(user.user_id)))
        await db.execute(text("""INSERT INTO transcript_segments
            (id,meeting_id,source,start_ms,end_ms,speaker_kind,speaker_guest_name,text,confidence,created_at,updated_at)
            VALUES (:sid,:m,'IMPORT',:ms,:ms+500,'GUEST',:name,:value,1,NOW(),NOW())"""), data)
    return {row["code"]: row["sid"] for row in data}


async def exercise():
    engine = create_async_engine(DB, hide_parameters=True)
    app = setup()
    sessions = app.state.sessions = async_sessionmaker(engine)
    mid = str(uuid4())
    actor = Actor(uuid4(), "USER", None)
    app.dependency_overrides[authenticate] = lambda: actor
    app.dependency_overrides[get_settings] = lambda: Settings(
        _env_file=None, llm_internal_base_url="http://local.test/v1", llm_internal_model="test")
    try:
        ids = await seed(sessions, mid, actor)
        cases = json.loads((SAMPLE / "qa-cases.json").read_text(encoding="utf8"))["cases"]
        async with sessions() as db:
            assert not await qa.excerpts(db, str(uuid4()), "demo", 12)
            assert len(await qa.excerpts(db, mid, "demo", 1)) == 1
            for case in cases:
                hits = await qa.excerpts(db, mid, case["question"], 12)
                assert len(hits) <= 12
                for source in case["expected"]["sources"]:
                    assert ids[source] in {r.id for r in hits}

        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
            async def ask(question):
                return await client.post(path(mid), json=dict(question=question))

            async def generate(self, system, prompt, schema):
                assert self.url == "http://local.test/v1/chat/completions"
                code = re.search(r"\[(S\d+)] \[01:12]", prompt)[1]
                return dict(found=True, answer="Ngày 18/12", sources=[code, "S999"])

            question = cases[0]["question"]
            with patch("app.summary.provider.LlmProvider.generate", generate):
                response = await ask(question)
                assert response.headers["cache-control"] == "no-store"
                assert response.json() == dict(answer="Ngày 18/12", found=True, aiGenerated=True, remainingToday=19,
                    sources=[dict(segmentId=ids["S010"], startMs=72000, speakerName="Lan")])
            with patch("app.summary.provider.LlmProvider.generate", side_effect=Failure("LLM_UNAVAILABLE")) as llm:
                assert (await ask(question)).status_code == 503
                miss = (await ask("xyzxyzxyz")).json()
                assert miss["remainingToday"] == 18 and not miss["found"] and not miss["sources"]
                assert llm.await_count == 1
            with patch("app.qa.provider_for", side_effect=Failure("LLM_MODE_UNAVAILABLE")):
                assert (await ask(question)).status_code == 409
            async with sessions.begin() as db:
                await db.execute(text("UPDATE qa_usage SET question_count=19 WHERE meeting_id=:m"), dict(m=mid))
            results = await asyncio.gather(ask("xyzxyzxyz"), ask("xyzxyzxyz"))
            ok, blocked = sorted(results, key=lambda r: r.status_code)
            assert ok.json()["remainingToday"] == 0
            assert blocked.status_code == 429 and blocked.json()["retryAfterSeconds"] > 0
            app.dependency_overrides[authenticate] = lambda: Actor(uuid4(), "USER", None)
            assert (await ask("xyzxyzxyz")).json()["remainingToday"] == 19
            async with sessions.begin() as db:
                await db.execute(text("UPDATE meeting_contexts SET transcript_purged_at=NOW() WHERE meeting_id=:m"),
                                 dict(m=mid))
            assert (await ask(question)).status_code == 410
    finally:
        async with sessions.begin() as db:
            await db.execute(text("DELETE FROM transcript_segments WHERE meeting_id=:m"), dict(m=mid))
            await db.execute(text("DELETE FROM meeting_contexts WHERE meeting_id=:m"), dict(m=mid))
        await engine.dispose()
