"""Job bền vững. Mỗi lượt chỉ xử lý một trạng thái, không giữ transaction khi gọi AI."""
import asyncio
import json
import logging
import time
from datetime import datetime, timezone
from uuid import UUID, uuid4

from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError

from app.ai_settings import for_job
from app.messaging import outbox, topics
from app.summary.backfill import transcribe, persist
from app.summary.prompts import prepare, summarize, verify
from app.summary.provider import Failure, provider_for

log = logging.getLogger(__name__)


async def publish(db, job, topic, **fields):
    key = UUID(job["meeting_id"])
    await outbox.append(db, topic, key, datetime.now(timezone.utc),
                        dict(meetingId=key, jobId=job["id"], **fields))


async def enqueue(db, event):
    # apply_event đã khóa meeting_contexts. Hai messageId khác nhau vẫn chỉ tạo một job.
    mid = event["meetingId"]
    if await db.scalar(text("SELECT id FROM processing_jobs WHERE meeting_id=:m FOR UPDATE"), {"m": mid}):
        return
    await db.execute(text("""UPDATE meeting_contexts SET participants=:people,bookmarks=:marks,
        agenda=:agenda,recording_id=:recording,title=:title,llm_mode=:mode WHERE meeting_id=:m"""),
        dict(m=mid, people=json.dumps(event.get("participants", [])), marks=json.dumps(event.get("bookmarks", [])),
             agenda=json.dumps(event.get("agenda", [])), recording=event.get("recordingId"),
             title=event["title"], mode=event["llmMode"]))
    if event["captureMode"] == "IMPORT":
        await db.execute(text("""UPDATE recordings SET status='USED',meeting_id=:m,
            updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:rid AND team_id=:team
            AND owner_id=:owner AND status='READY' AND meeting_id IS NULL"""),
            dict(m=mid, rid=event.get("recordingId"), team=event["teamId"], owner=event["hostId"]))
    job = dict(id=str(uuid4()), meeting_id=mid, mode=event["llmMode"])
    # Để luồng trực tiếp kịp chốt khung cuối.
    await db.execute(text("""INSERT INTO processing_jobs
        (id,meeting_id,llm_mode,sequence,next_attempt_at,created_at,updated_at)
        VALUES (:id,:meeting_id,:mode,1,UTC_TIMESTAMP(6)+INTERVAL 5 SECOND,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))"""), job)
    await publish(db, job, topics.PROCESSING_PROGRESSED, status="PENDING", sequence=1, reprocessCount=0)


async def claim(sessions, meeting_id=None):
    async with sessions.begin() as db:
        row = (await db.execute(text("""SELECT * FROM processing_jobs
            WHERE status IN ('PENDING','TRANSCRIBING','SUMMARIZING')
            AND (:mid IS NULL OR meeting_id=:mid)
            AND (next_attempt_at IS NULL OR next_attempt_at<=UTC_TIMESTAMP(6))
            AND (locked_until IS NULL OR locked_until<=UTC_TIMESTAMP(6))
            ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED"""), {"mid": meeting_id})).mappings().first()
        if not row:
            return
        job = dict(row, owner=str(uuid4()))
        await db.execute(text("""UPDATE processing_jobs SET locked_by=:owner,
            locked_until=UTC_TIMESTAMP(6)+INTERVAL 120 SECOND,started_at=COALESCE(started_at,UTC_TIMESTAMP(6))
            WHERE id=:id"""), job)
        context = (await db.execute(text("""SELECT host_id,title,timezone,started_at,capture_mode,
            recording_id,participants,agenda,bookmarks,transcript_purged_at FROM meeting_contexts
            WHERE meeting_id=:meeting_id"""), job)).mappings().one()
        job["ai_config"] = await for_job(db, row["started_at"])
        return job | dict(context)


async def renew(sessions, job):
    while True:
        await asyncio.sleep(30)
        async with sessions.begin() as db:
            if not (await db.execute(text("""UPDATE processing_jobs SET
                locked_until=UTC_TIMESTAMP(6)+INTERVAL 120 SECOND WHERE id=:id AND locked_by=:owner"""), job)).rowcount:
                return


async def transition(db, job, status, reason=None):
    seq = job["sequence"] + 1
    attempts = job["attempt"] + 1
    await db.execute(text("""UPDATE processing_jobs SET status=:target,sequence=:seq,attempt=:tries,
        failed_stage=:stage,failure_reason=:reason,locked_by=NULL,locked_until=NULL,next_attempt_at=NULL,
        updated_at=UTC_TIMESTAMP(6),version=version+1,
        completed_at=IF(:target IN ('FAILED','COMPLETED'),UTC_TIMESTAMP(6),NULL)
        WHERE id=:id"""), dict(id=job["id"], target=status, seq=seq, reason=reason,
                              tries=attempts if reason else 0, stage=job["status"] if reason else None))
    if status == "COMPLETED":
        # Với hạn 0, meeting.ended để trống hạn cho tới khi xử lý xong.
        await db.execute(text("""UPDATE meeting_contexts SET audio_expires_at=UTC_TIMESTAMP(6)
            WHERE meeting_id=:m AND status='ENDED' AND audio_expires_at IS NULL
            AND audio_purged_at IS NULL"""), {"m": job["meeting_id"]})
    if reason:
        await publish(db, job, topics.PROCESSING_FAILED, sequence=seq, hostId=job["host_id"],
                      stage=job["status"], reason=reason, attempts=attempts,
                      retryable=reason != "INSUFFICIENT_CONTENT")
    else:
        await publish(db, job, topics.PROCESSING_PROGRESSED, sequence=seq, status=status,
                      reprocessCount=job["reprocess_count"])


async def generate(state, settings, job):
    async with state.sessions() as db:
        rows = (await db.execute(text("""SELECT s.*,l.assigned_user_id,l.guest_name FROM transcript_segments s
            LEFT JOIN speaker_labels l ON s.meeting_id=l.meeting_id AND l.label=s.speaker_label
            WHERE s.meeting_id=:meeting_id AND s.status='FINAL' ORDER BY s.start_ms,s.id"""), job)).all()
        config = job["ai_config"]
        version = config["summary_prompt_version"] if config else "summary-v1"
        template = (await db.execute(text("""SELECT * FROM prompt_templates
            WHERE prompt_version=:v AND kind='SUMMARY'"""), {"v": version})).mappings().first()
    fields, lines, ids, users = prepare(job, rows)
    provider = provider_for(job["llm_mode"], settings, config)
    start = time.monotonic()
    result = await summarize(provider, template, fields, lines)
    content, dropped, invalid = verify(result, ids, users)
    log.info("Job %s invalidEvidenceCount=%d droppedItemCount=%d", job["id"], invalid, dropped)
    return dict(content=content, dropped=dropped, prompt=version, model=provider.model,
                tokens_in=provider.input_tokens, tokens_out=provider.output_tokens,
                latency=round((time.monotonic()-start)*1000))


async def save_result(db, job, result):
    await db.execute(text("""INSERT INTO ai_results (id,job_id,meeting_id,kind,generation,prompt_version,
        llm_mode,model,output,input_tokens,output_tokens,latency_ms,created_at) VALUES
        (:rid,:id,:meeting_id,'SUMMARY',:generation,:prompt,:llm_mode,:model,:output,:tokens_in,:tokens_out,
        :latency,UTC_TIMESTAMP(6))"""), job | result | dict(rid=str(uuid4()), output=json.dumps(result["content"])))
    await publish(db, job, topics.SUMMARY_GENERATED, hostId=job["host_id"], generation=job["generation"],
                  llmMode=job["llm_mode"], promptVersion=result["prompt"], content=result["content"],
                  droppedItemCount=result["dropped"])
    await transition(db, job, "EXTRACTING" if job["reextract_tasks"] else "COMPLETED")


async def step(state, settings, job):
    stage = job["status"]
    failure = None
    try:
        if job["transcript_purged_at"] and stage != "PENDING":
            raise Failure("INSUFFICIENT_CONTENT")
        if stage == "TRANSCRIBING":
            result = await transcribe(state, job)
        elif stage == "SUMMARIZING":
            result = await generate(state, settings, job)
    except SQLAlchemyError:
        raise
    except Failure as exc:
        failure = exc
    except Exception as exc:
        log.warning("Job %s: %s", job["id"], type(exc).__name__)
        failure = Failure("TRANSCRIPTION_FAILED" if stage == "TRANSCRIBING" else "LLM_UNAVAILABLE")

    async with state.sessions.begin() as db:
        # Kiểm lại quyền sở hữu sau bước chạy dài, kể cả khi worker khác đã nhận lại job.
        await db.execute(text("SELECT meeting_id FROM meeting_contexts WHERE meeting_id=:meeting_id FOR UPDATE"), job)
        if not await db.scalar(text("SELECT id FROM processing_jobs WHERE id=:id AND locked_by=:owner FOR UPDATE"), job):
            return
        if failure and failure.transient and job["attempt"] < 2:
            await db.execute(text("""UPDATE processing_jobs SET attempt=attempt+1,locked_by=NULL,locked_until=NULL,
                updated_at=UTC_TIMESTAMP(6),next_attempt_at=TIMESTAMPADD(SECOND,:delay,UTC_TIMESTAMP(6))
                WHERE id=:id"""), dict(id=job["id"], delay=2 ** (job["attempt"] + 1)))
        elif failure:
            await transition(db, job, "FAILED", failure.reason)
        elif stage == "PENDING":
            needs_audio = job["capture_mode"] != "PER_DEVICE" or await db.scalar(text(
                "SELECT 1 FROM audio_chunks WHERE meeting_id=:meeting_id AND transcribed=FALSE LIMIT 1"), job)
            await transition(db, job, "TRANSCRIBING" if needs_audio else "SUMMARIZING")
        elif stage == "TRANSCRIBING":
            await persist(db, job, result)
            await transition(db, job, "SUMMARIZING")
        else:
            await save_result(db, job, result)
    # Đánh thức sau commit để worker thấy mốc vừa lưu, kể cả khi hoàn tất ở bước trích xuất.
    if stage in ("SUMMARIZING", "EXTRACTING") and hasattr(state, "retention_wakeup"):
        state.retention_wakeup.set()


async def run_worker(state, settings):
    while True:
        try:
            job = await claim(state.sessions)
            if not job:
                await asyncio.sleep(1)
                continue
            pulse = asyncio.create_task(renew(state.sessions, job))
            try:
                await step(state, settings, job)
            finally:
                pulse.cancel()
                await asyncio.gather(pulse, return_exceptions=True)
        except Exception as exc:
            log.warning("Lỗi worker sau họp (%s)", type(exc).__name__)
            await asyncio.sleep(2)
