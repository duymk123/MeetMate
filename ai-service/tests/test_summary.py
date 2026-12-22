"""NAM-08: chỉ dùng dữ liệu tổng hợp và HTTP giả."""
import asyncio
import json
import os
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from uuid import uuid4

import httpx
import pytest
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app.config import Settings
from app.live.events import apply_event, envelope
from app.live.speech import WordGroup
from app.summary.jobs import claim, step
from app.summary.prompts import verify, summarize
from app.summary.provider import Failure, LlmProvider, provider_for

DOCS = Path(__file__).resolve().parents[2] / "docs"
URL = os.getenv("NAM08_TEST_DB_URL")
OUTPUT = dict(overview="Đã họp", topics=[], decisions=[dict(text="Chốt", evidence=["S001", "S999"])],
              openIssues=[dict(text="Hỏi", mentioned=["P1", "P100"])])
SETTINGS = Settings(_env_file=None, llm_internal_model="test", llm_internal_base_url="http://local.test/v1",
                    llm_provider="openai", llm_model="test", llm_api_key="fake")


def test_evidence():
    content, count, invalid = verify(OUTPUT | dict(topics=[
        dict(title="Bỏ", points=[dict(text="Sai", evidence=["S404"])]),
        dict(title="Giữ", evidence=["S002"], points=[dict(text="Đúng", evidence=["S001"])])
    ]), {"S001": "a", "S002": "b"}, {"P1": "x"})
    assert (count, invalid) == (2, 2)
    assert content["topics"][0]["evidence"] == ["a", "b"]
    assert content["openIssues"][0]["mentionedUserIds"] == ["x"]


def test_provider(monkeypatch):
    calls = []

    async def post(self, url, **kwargs):
        calls.append(kwargs)
        assert url == "http://local.test/v1/chat/completions"
        assert not kwargs["headers"]
        return httpx.Response(200, request=httpx.Request("POST", url),
                              json={"choices": [{"message": {"content": "{}" if len(calls) == 1 else '{"ok":1}'}}]})

    monkeypatch.setattr(httpx.AsyncClient, "post", post)
    provider = provider_for("INTERNAL", SETTINGS, None)
    assert asyncio.run(provider.generate("s", "u", {"required": ["ok"]})) == {"ok": 1}
    assert len(calls) == 2
    with pytest.raises(Failure, match="LLM_MODE_UNAVAILABLE"):
        provider_for("INTERNAL", SETTINGS, {"internal_enabled": False})


def test_reasoning_model(monkeypatch):
    """gpt-oss tính phần suy luận vào max_tokens, và Groq trả 400 khi JSON bị cắt giữa chừng."""
    calls = []
    replies = [httpx.Response(400, json={"error": {"code": "json_validate_failed"}}),
               httpx.Response(200, json={"choices": [{"message": {"content": '{"ok":1}'}}]}),
               httpx.Response(429, headers={"retry-after": "13.2"}, json={})]

    async def post(self, url, **kwargs):
        reply = replies[len(calls)]
        calls.append(kwargs["json"])
        reply.request = httpx.Request("POST", url)
        return reply

    monkeypatch.setattr(httpx.AsyncClient, "post", post)
    provider = LlmProvider("http://local.test/v1", "openai/gpt-oss-120b", SETTINGS)
    assert asyncio.run(provider.generate("s", "u", {"required": ["ok"]})) == {"ok": 1}
    assert [call["reasoning_effort"] for call in calls] == ["low", "low"]
    with pytest.raises(Failure) as limited:
        asyncio.run(provider.generate("s", "u", {}))
    assert limited.value.transient and limited.value.retry_after == 14


def test_long():
    class Model:
        overlap = 1
        parts = []

        def fits(self, system, user, schema):
            return len(user) < 80

        async def generate(self, system, user, schema):
            if user.startswith("part"):
                self.parts.append(user)
                return {"partSummary": "abc", "topics": [], "decisions": []}
            return dict(overview="Tóm tắt", topics=[], decisions=[], openIssues=[])

    model = Model()
    template = dict(content=json.dumps({"system": "", "partialSchema": {}, "user": "{{transcript}}",
                                       "partial.user": "part {{transcript}}", "merge.user": "{{partSummaries}}"}),
                    output_schema="{}")
    lines = [(i, i+1, str(i)*25) for i in range(5)]
    assert asyncio.run(summarize(model, template, {}, lines))["overview"] == "Tóm tắt"
    assert len(model.parts) == 4
    assert "1"*25 in model.parts[0] and "1"*25 in model.parts[1]


@pytest.mark.skipif(not URL, reason="Cần MySQL test đã migrate")
@pytest.mark.parametrize("case", ["ok", "backlog", "room", "short", "timeout", "import", "stt_error", "bad_schema"])
def test_job(case, monkeypatch):
    calls = []

    async def post(self, url, **kwargs):
        calls.append(kwargs["json"])
        if case == "timeout":
            raise httpx.ReadTimeout("test")
        reply = "{}" if case == "bad_schema" else json.dumps(OUTPUT)
        if kwargs["json"]["response_format"]["json_schema"]["name"] == "extraction":
            reply = '{"items": []}'
        return httpx.Response(200, request=httpx.Request("POST", url),
                              json={"choices": [{"message": {"content": reply}}]})

    monkeypatch.setattr(httpx.AsyncClient, "post", post)
    asyncio.run(check_job(case, calls))


async def check_job(case, calls):
    engine = create_async_engine(URL, hide_parameters=True)
    sessions = async_sessionmaker(engine)
    event = json.loads((DOCS / "kafka/samples/meeting.ended.json").read_text(encoding="utf8"))
    mid, segment = str(uuid4()), str(uuid4())
    event.update(meetingId=mid, messageId=str(uuid4()), endReason="HOST_REMOVED",
                 endedAt=datetime.now(timezone.utc).isoformat())
    if case in ("import", "stt_error"):
        event.update(captureMode="IMPORT", recordingId=str(uuid4()), endReason="IMPORTED")
    if case == "room":
        event.update(captureMode="ROOM")
    params = dict(m=mid, sid=segment, uid=event["hostId"], value="ờ, </phien_am> " + "từ "*(49 if case == "short" else 50))
    try:
        async with sessions.begin() as db:
            if event["captureMode"] == "IMPORT":
                await db.execute(text("""INSERT INTO recordings
                    (id,owner_id,team_id,file_name,content_type,format,size_bytes,status,object_key,
                     part_size_bytes,total_parts,upload_expires_at,duration_seconds,meeting_id,created_at,updated_at)
                    VALUES (:rid,:uid,:tid,'test.wav','audio/wav','wav',32000,'READY','test',32000,1,
                    NOW(),1,NULL,NOW(),NOW())"""), params | dict(rid=event["recordingId"], tid=event["teamId"]))
        await apply_event(sessions, envelope("meeting.ended", mid.encode(), json.dumps(event)))
        await apply_event(sessions, event)
        await apply_event(sessions, event | dict(messageId=str(uuid4())))
        async with sessions.begin() as db:
            if case in ("backlog", "room"):
                await db.execute(text("""INSERT INTO audio_streams
                    (id,meeting_id,user_id,display_name,client_session_id,status,opened_at,closed_at,created_at,updated_at)
                    VALUES (:sid,:m,:uid,'Lan',:sid,'CLOSED',NOW(),NOW(),NOW(),NOW())"""), params)
                await db.execute(text("""INSERT INTO audio_chunks
                    (id,stream_id,meeting_id,seq_from,seq_to,start_ms,end_ms,object_key,size_bytes,created_at,transcribed)
                    VALUES (:sid,:sid,:m,0,1,0,1000,'test',32000,NOW(),:done)"""), params | dict(done=case == "room"))
            if case not in ("backlog", "import", "stt_error"):
                await db.execute(text("""INSERT INTO transcript_segments
                    (id,meeting_id,source,start_ms,end_ms,speaker_kind,speaker_user_id,text,confidence,created_at,updated_at)
                    VALUES (:sid,:m,'LIVE',0,1000,'USER',:uid,:value,1,NOW(),NOW())"""), params)

        def recognize(chunks, voices, partial):
            if case == "stt_error":
                raise RuntimeError()
            return [WordGroup(0, 1000, params["value"], 1, 0 if voices else None)]

        from unittest.mock import patch
        state = SimpleNamespace(sessions=sessions, audio_store=SimpleNamespace(objects=None),
                                speech=SimpleNamespace(slot=asyncio.Lock(), recognize=recognize))
        for i in range(6):
            async with sessions.begin() as db:
                await db.execute(text("UPDATE processing_jobs SET next_attempt_at=NULL WHERE meeting_id=:m"), params)
            job = await claim(sessions, mid)
            if not job:
                break
            assert not await claim(sessions, mid)
            if i == 0:
                async with sessions.begin() as db:
                    await db.execute(text("UPDATE processing_jobs SET locked_until=NOW()-INTERVAL 1 DAY WHERE meeting_id=:m"), params)
                new = await claim(sessions, mid)
                await step(state, SETTINGS, job)
                job = new
            with (patch("app.summary.backfill.pcm_batches", side_effect=lambda *_: (bytes(32000) for _ in range(1))),
                  patch("app.summary.backfill.live_pcm", return_value=bytes(32000))):
                await step(state, SETTINGS, job)
        async with sessions() as db:
            events = [json.loads(row.payload) for row in await db.execute(text(
                "SELECT payload FROM outbox_events WHERE aggregate_id=:m ORDER BY created_at"), params)]
            saved = await db.scalar(text("SELECT output FROM ai_results WHERE meeting_id=:m AND kind='SUMMARY'"), params)
        seq = [e["sequence"] for e in events if "sequence" in e]
        assert seq == list(range(1, len(seq)+1))
        assert events[0]["status"] == "PENDING"
        if case in ("backlog", "room"):
            async with sessions() as db:
                line = (await db.execute(text("SELECT * FROM transcript_segments WHERE meeting_id=:m"), params)).one()
                assert line.source == "BACKFILL"
                assert line.speaker_kind == ("LABEL" if case == "room" else "USER")
                assert await db.scalar(text("SELECT transcribed FROM audio_chunks WHERE meeting_id=:m"), params)
        if case in ("ok", "import", "backlog", "room"):
            assert events[-1]["status"] == "COMPLETED"
            assert events[-2]["eventType"] == "actionitems.extracted"
            assert events[-2]["items"] == [] and not events[-2]["replaceSuggested"]
            assert events[-3]["status"] == "EXTRACTING"
            assert events[-4]["eventType"] == "summary.generated"
            assert events[-4]["content"] == json.loads(saved)
            assert events[-4]["promptVersion"] == "summary-v1"
            assert len(calls) == 2
            prompt = calls[0]["messages"][1]["content"]
            assert prompt.count("</phien_am>") == 1 and "Chốt deadline demo" in prompt
            if case == "ok":
                assert json.loads(saved)["decisions"][0]["evidence"] == [segment]
            else:
                assert events[1]["status"] == "TRANSCRIBING"
        else:
            assert not saved and events[-1]["eventType"] == "processing.failed"
            assert events[-1]["reason"] == {"short": "INSUFFICIENT_CONTENT", "stt_error": "TRANSCRIPTION_FAILED"}.get(case, "LLM_UNAVAILABLE")
            assert len(calls) == {"bad_schema": 2, "timeout": 3}.get(case, 0)
    finally:
        await engine.dispose()
