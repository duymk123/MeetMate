"""NAM-10 / UC-SUM-04. Chạy với MySQL riêng đã migrate, không dùng dữ liệu cuộc họp thật."""
import asyncio
import json
import os
from contextlib import asynccontextmanager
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
from app.config import Settings
from app.live.events import apply_event
from app.messaging import outbox
from app.security import ServiceCaller, authenticate
from app.summary.jobs import claim, step
from app.summary.prompts import speaker_name
from app.summary.provider import LlmProvider

DB = os.getenv("NAM10_TEST_DB_URL")
MYSQL = pytest.mark.skipif(not DB, reason="Cần NAM10_TEST_DB_URL trỏ tới MySQL test đã migrate")
DOCS = Path(__file__).resolve().parents[2] / "docs"


@pytest.mark.parametrize("kind, expected", [("USER", "Lan"), ("LABEL", "Minh"), ("GUEST", "Khách mời")])
def test_segment_speaker_takes_precedence_over_original_label(kind, expected):
    # A2 của UC-TRANS-04: sửa một đoạn không đổi ánh xạ chung của SPEAKER_1.
    row = SimpleNamespace(speaker_kind=kind, speaker_label="SPEAKER_1", assigned_user_id="2", guest_name=None,
                          speaker_user_id="1" if kind == "USER" else None,
                          speaker_guest_name="Khách mời" if kind == "GUEST" else None)
    assert speaker_name(row, {"1": "Lan", "2": "Minh"}) == expected


@asynccontextmanager
async def failed_meeting():
    engine = create_async_engine(DB, hide_parameters=True)
    app = FastAPI()
    errors.install(app)
    app.include_router(router)
    app.dependency_overrides[authenticate] = lambda: ServiceCaller("meetmate-meeting-service", "SVC_MEETING")
    app.state.sessions = async_sessionmaker(engine)
    app.state.tasks = SimpleNamespace(existing=AsyncMock())
    event = json.loads((DOCS / "kafka/samples/meeting.ended.json").read_text(encoding="utf8"))
    mid = str(uuid4())
    end = datetime.now(timezone.utc)
    event.update(meetingId=mid, messageId=str(uuid4()), llmMode="INTERNAL", captureMode="ROOM",
                 startedAt=(end - timedelta(hours=1)).isoformat(), endedAt=end.isoformat())
    try:
        await apply_event(app.state.sessions, event)
        async with app.state.sessions.begin() as db:
            await db.execute(text("""UPDATE processing_jobs SET status='FAILED',failed_stage='SUMMARIZING',
                failure_reason='LLM_UNAVAILABLE',attempt=3,transcription_progress=1,sequence=4,
                started_at=UTC_TIMESTAMP(6),completed_at=UTC_TIMESTAMP(6) WHERE meeting_id=:m"""), {"m": mid})
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://ai.test") as http:
            async def submit():
                return await http.post(f"/internal/meetings/{mid}/reprocess",
                                       json=dict(requestedBy=event["hostId"], reextractTasks=False))

            yield app.state, mid, submit
    finally:
        await engine.dispose()


@MYSQL
def test_concurrent_regeneration_resets_failed_job_once():
    async def check():
        async with failed_meeting() as (state, mid, submit):
            results = await asyncio.gather(submit(), submit())
            ok, busy = sorted(results, key=lambda r: r.status_code)
            assert ok.status_code == 202
            assert busy.status_code == 409 and busy.json()["code"] == "PROCESSING_IN_PROGRESS"
            async with state.sessions() as db:
                job = (await db.execute(text("SELECT * FROM processing_jobs WHERE meeting_id=:m"), {"m": mid})).one()
                events = [json.loads(r.payload) for r in await db.execute(text(
                    "SELECT payload FROM outbox_events WHERE aggregate_id=:m"), {"m": mid})]
            response = ok.json()
            assert datetime.fromisoformat(response.pop("updatedAt")) == job.updated_at.replace(tzinfo=timezone.utc)
            assert response == dict(meetingId=mid, status="PENDING", attempt=0, reprocessCount=1)
            assert (job.status, job.generation, job.reprocess_count, job.sequence) == ("PENDING", 2, 1, 5)
            assert job.attempt == 0 and not job.reextract_tasks
            cleared = (job.started_at, job.completed_at, job.next_attempt_at, job.locked_by, job.locked_until,
                       job.failure_reason, job.failed_stage, job.transcription_progress)
            assert all(value is None for value in cleared)
            assert [(e["eventType"], e["status"], e["sequence"]) for e in events if e["reprocessCount"] == 1] == [
                ("processing.progressed", "PENDING", 5)]

    asyncio.run(check())


@MYSQL
def test_rollback_and_expiration_do_not_consume_a_regeneration(monkeypatch):
    async def check():
        async with failed_meeting() as (state, mid, submit):
            with monkeypatch.context() as patch:
                patch.setattr(outbox, "append", AsyncMock(side_effect=RuntimeError("outbox unavailable")))
                with pytest.raises(RuntimeError, match="outbox unavailable"):
                    await submit()
            async with state.sessions.begin() as db:
                await db.execute(text("""UPDATE meeting_contexts SET transcript_expires_at=UTC_TIMESTAMP(6)
                    WHERE meeting_id=:m"""), {"m": mid})
            expired = await submit()
            assert expired.status_code == 410 and expired.json()["code"] == "TRANSCRIPT_EXPIRED"
            async with state.sessions() as db:
                job = (await db.execute(text("""SELECT status,generation,reprocess_count,sequence FROM processing_jobs
                    WHERE meeting_id=:m"""), {"m": mid})).one()
                assert tuple(job) == ("FAILED", 1, 0, 4)
                assert await db.scalar(text("SELECT COUNT(*) FROM outbox_events WHERE aggregate_id=:m"), {"m": mid}) == 1

    asyncio.run(check())


@MYSQL
def test_regenerate_uses_current_transcript_and_retains_each_generation(monkeypatch):
    prompts = []

    async def generate(self, system, user, schema):
        prompts.append(user)
        return dict(overview=f"Bản tạo lại {len(prompts)}", topics=[], decisions=[], openIssues=[])

    monkeypatch.setattr(LlmProvider, "generate", generate)
    settings = Settings(_env_file=None, llm_internal_model="test", llm_internal_base_url="http://local.test/v1")

    async def check():
        async with failed_meeting() as (state, mid, submit):
            params = dict(m=mid, sid=str(uuid4()), label=str(uuid4()), duplicate=str(uuid4()))
            async with state.sessions.begin() as db:
                await db.execute(text("""INSERT INTO speaker_labels (id,meeting_id,label,guest_name,created_at,updated_at)
                    VALUES (:label,:m,'SPEAKER_1','Khách A',NOW(),NOW())"""), params)
                await db.execute(text("""INSERT INTO transcript_segments (id,meeting_id,source,start_ms,end_ms,
                    speaker_kind,speaker_label,text,confidence,status,duplicate_of_id,created_at,updated_at) VALUES
                    (:sid,:m,'BACKFILL',0,1000,'LABEL','SPEAKER_1',REPEAT('nội dung mẫu ',20),1,'FINAL',NULL,NOW(),NOW()),
                    (:duplicate,:m,'BACKFILL',0,1000,'LABEL','SPEAKER_1','bị trùng',1,'DUPLICATE',:sid,NOW(),NOW())"""),
                    params)

            for count in range(1, 6):
                if count == 2:
                    async with state.sessions.begin() as db:
                        await db.execute(text("""UPDATE transcript_segments SET text=REPEAT('đã hiệu chỉnh ',20),
                            edited=TRUE WHERE id=:sid"""), params)
                        await db.execute(text("UPDATE speaker_labels SET guest_name='Khách B' WHERE id=:label"), params)
                response = await submit()
                assert response.status_code == 202 and response.json()["reprocessCount"] == count
                # ROOM cũng phải bỏ qua STT để không làm mất các đoạn đã sửa.
                for stage in ("PENDING", "SUMMARIZING"):
                    job = await claim(state.sessions, mid)
                    assert (job["status"], job["generation"], job["llm_mode"]) == (stage, count + 1, "INTERNAL")
                    await step(state, settings, job)
                assert await claim(state.sessions, mid) is None

            limit = await submit()
            assert limit.status_code == 409 and limit.json()["code"] == "REPROCESS_LIMIT_REACHED"
            state.tasks.existing.assert_not_awaited()
            assert len(prompts) == 5 and "Khách A: nội dung mẫu" in prompts[0]
            assert all("Khách B: đã hiệu chỉnh" in p and "nội dung mẫu" not in p for p in prompts[1:])
            assert all("bị trùng" not in p for p in prompts)
            async with state.sessions() as db:
                results = (await db.execute(text("""SELECT generation,kind,output FROM ai_results
                    WHERE meeting_id=:m ORDER BY generation"""), params)).all()
                assert [(r.generation, r.kind, json.loads(r.output)["overview"]) for r in results] == [
                    (n + 1, "SUMMARY", f"Bản tạo lại {n}") for n in range(1, 6)]
                messages = [json.loads(r.payload) for r in await db.execute(text("""SELECT payload FROM outbox_events
                    WHERE aggregate_id=:m AND event_type='summary.generated'"""), params)]
                assert sorted(e["generation"] for e in messages) == [2, 3, 4, 5, 6]
                final = (await db.execute(text("""SELECT status,generation,reprocess_count FROM processing_jobs
                    WHERE meeting_id=:m"""), params)).one()
                assert tuple(final) == ("COMPLETED", 6, 5)

    asyncio.run(check())
