"""Phiên âm trực tiếp và xem lại theo quyền người được mời."""
import asyncio
from datetime import timezone
from typing import Annotated
from uuid import UUID

import httpx
from fastapi import APIRouter, Depends, Query, Request
from sqlalchemy import bindparam, text

from app.errors import BusinessError
from app.live.protocol import AudioError
from app.live.playback import clip
from app.live.store import now
from app.security import Actor, current_actor

router = APIRouter()


def to_segment(row, available, names=None):
    kind = row.speaker_kind
    if kind == "USER":
        speaker = dict(kind=kind, speakerKey=f"user:{row.speaker_user_id}", userId=row.speaker_user_id,
                       displayName=row.display_name or (names or {}).get(row.speaker_user_id) or "Người tham gia")
    elif kind == "LABEL":
        speaker = dict(kind=kind, speakerKey=f"label:{row.speaker_label}", label=row.speaker_label,
                       displayName="Người nói " + row.speaker_label.removeprefix("SPEAKER_"))
    else:
        speaker = dict(kind=kind, speakerKey=f"guest:{row.speaker_guest_name}", displayName=row.speaker_guest_name)
    return dict(segmentId=row.id, startMs=row.start_ms, endMs=row.end_ms, speaker=speaker, text=row.text,
                confidence=float(row.confidence), lowConfidence=float(row.confidence) < 0.70,
                edited=bool(row.edited), version=row.version, audioAvailable=available)


async def check_view(request, meetingId, actor):
    try:
        participant = await request.app.state.meetings.participant(meetingId, actor.user_id)
        if participant["status"] not in {"INVITED", "JOINED", "LEFT"}:
            raise AudioError("FORBIDDEN")
    except AudioError:
        raise BusinessError(404, "NOT_FOUND", "Không tìm thấy cuộc họp") from None
    except (httpx.HTTPError, RuntimeError):
        raise BusinessError(503, "SERVICE_UNAVAILABLE", "Chưa kiểm tra được quyền xem") from None


@router.get("/api/v1/transcripts/{meetingId}/processing")
async def processing(meetingId: UUID, request: Request, actor: Annotated[Actor, Depends(current_actor)]):
    """UC-SUM-01/02. Chỉ người được mời mới được biết trạng thái xử lý."""
    await check_view(request, meetingId, actor)
    async with request.app.state.sessions() as db:
        job = (await db.execute(text("""SELECT status, failure_reason, attempt, reprocess_count,
            transcription_progress, updated_at FROM processing_jobs WHERE meeting_id=:id"""),
            {"id": str(meetingId)})).first()
    if job is None:
        raise BusinessError(404, "NOT_FOUND", "Không tìm thấy tiến độ xử lý")
    return dict(meetingId=meetingId, status=job.status, attempt=job.attempt, reprocessCount=job.reprocess_count,
                failureReason=job.failure_reason if job.status == "FAILED" else None,
                transcriptionProgress=job.transcription_progress if job.status == "TRANSCRIBING" else None,
                updatedAt=job.updated_at.replace(tzinfo=timezone.utc))


async def meeting_context(db, args):
    context = (await db.execute(text("SELECT * FROM meeting_contexts WHERE meeting_id=:m"), args)).mappings().first()
    if context and (context["transcript_purged_at"] or
                    context["transcript_expires_at"] and context["transcript_expires_at"] <= now()):
        raise BusinessError(410, "TRANSCRIPT_EXPIRED", "Phiên âm đã hết hạn lưu")
    return context


def deleted_at(context):
    if context["audio_purged_at"]:
        return context["audio_purged_at"]
    expires = context["audio_expires_at"]
    return expires if expires and expires <= now() else None


@router.get("/api/v1/transcripts/{meetingId}/segments")
async def list_segments(meetingId: UUID, request: Request, actor: Annotated[Actor, Depends(current_actor)],
                        fromMs: Annotated[int, Query(ge=0)] = 0, limit: Annotated[int, Query(ge=1, le=500)] = 200,
                        speakerKey: Annotated[list[str] | None, Query()] = None):
    await check_view(request, meetingId, actor)
    async with request.app.state.sessions() as db:
        args = dict(m=str(meetingId), start=fromMs, n=limit+1)
        context = await meeting_context(db, args)
        sql = """SELECT s.*, a.display_name FROM transcript_segments s LEFT JOIN audio_streams a
            ON a.id=s.stream_id AND a.meeting_id=s.meeting_id AND a.user_id=s.speaker_user_id
            WHERE s.meeting_id=:m AND s.status='FINAL' AND s.start_ms>=:start"""
        if speakerKey:
            sql += """ AND CASE s.speaker_kind WHEN 'USER' THEN CONCAT('user:',s.speaker_user_id)
               WHEN 'LABEL' THEN CONCAT('label:',s.speaker_label) ELSE CONCAT('guest:',s.speaker_guest_name) END IN :keys"""
            args["keys"] = speakerKey

        async def fetch(tail):
            query = text(sql + tail)
            if speakerKey:
                query = query.bindparams(bindparam("keys", expanding=True))
            return (await db.execute(query, args)).all()

        rows = await fetch(" ORDER BY s.start_ms,s.id LIMIT :n")
        cursor = None
        if len(rows) > limit:
            cursor = rows[-1].start_ms
            page = [row for row in rows if row.start_ms < cursor]
            if not page:
                # Con trỏ OpenAPI chỉ có mili giây: không được cắt đôi nhóm cùng startMs.
                args["same"] = cursor
                page = await fetch(" AND s.start_ms=:same ORDER BY s.id")
                after = await fetch(" AND s.start_ms>:same ORDER BY s.start_ms LIMIT 1")
                cursor = after[0].start_ms if after else None
            rows = page
        available = bool(context and not deleted_at(context))
        names = await participant_names(request, meetingId) if any(
            r.speaker_kind == "USER" and not r.display_name for r in rows) else {}
        result = dict(meetingId=meetingId, segments=[to_segment(r, available, names) for r in rows],
                      hasMore=cursor is not None, nextFromMs=cursor)
        for field, key in (("audio_expires_at", "audioExpiresAt"), ("transcript_expires_at", "transcriptExpiresAt")):
            if context and context[field]:
                result[key] = context[field].replace(tzinfo=timezone.utc)
        return result


async def participant_names(request, meeting_id):
    try:
        detail = await request.app.state.meetings.detail(meeting_id)
    except AudioError:
        raise BusinessError(404, "NOT_FOUND", "Không tìm thấy cuộc họp") from None
    except (httpx.HTTPError, RuntimeError):
        raise BusinessError(503, "SERVICE_UNAVAILABLE", "Chưa tải được tên người nói") from None
    return {p["userId"]: p["displayName"] for p in detail["participants"]}


@router.get("/api/v1/transcripts/{meetingId}/speakers")
async def list_speakers(meetingId: UUID, request: Request, actor: Annotated[Actor, Depends(current_actor)]):
    await check_view(request, meetingId, actor)
    args = {"m": str(meetingId)}
    async with request.app.state.sessions() as db:
        context = await meeting_context(db, args)
        labels = (await db.execute(text("""SELECT label,assigned_user_id,guest_name,version
            FROM speaker_labels WHERE meeting_id=:m ORDER BY LENGTH(label),label"""), args)).all()
        if not labels:
            return []
        rows = (await db.execute(text("""SELECT * FROM (
            SELECT s.*, a.display_name, COUNT(*) OVER (PARTITION BY s.speaker_label) AS total,
                ROW_NUMBER() OVER (PARTITION BY s.speaker_label ORDER BY s.start_ms,s.id) AS sample_no
            FROM transcript_segments s LEFT JOIN audio_streams a ON a.id=s.stream_id
                AND a.meeting_id=s.meeting_id AND a.user_id=s.speaker_user_id
            WHERE s.meeting_id=:m AND s.status='FINAL' AND s.speaker_label IS NOT NULL
            ) samples WHERE sample_no<=3 ORDER BY sample_no"""), args)).all()
    names = await participant_names(request, meetingId) if any(l.assigned_user_id for l in labels) else {}
    result = {}
    for item in labels:
        name = item.guest_name or names.get(item.assigned_user_id) or "Người nói " + item.label.removeprefix("SPEAKER_")
        result[item.label] = dict(label=item.label, assignedUserId=item.assigned_user_id, guestName=item.guest_name,
                                  displayName=name, segmentCount=0, samples=[], version=item.version)
    for row in rows:
        if row.speaker_label in result:
            label = result[row.speaker_label]
            label["segmentCount"] = row.total
            label["samples"].append(to_segment(row, not deleted_at(context), names))
    return list(result.values())


@router.get("/api/v1/transcripts/{meetingId}/segments/{segmentId}/audio")
async def segment_audio(meetingId: UUID, segmentId: UUID, request: Request,
                        actor: Annotated[Actor, Depends(current_actor)]):
    await check_view(request, meetingId, actor)
    args = {"m": str(meetingId), "id": str(segmentId)}
    async with request.app.state.sessions() as db:
        context = await meeting_context(db, args)
        segment = (await db.execute(text("""SELECT stream_id,start_ms,end_ms,source FROM transcript_segments
            WHERE meeting_id=:m AND id=:id AND status='FINAL'"""), args)).first()
        if not context or not segment or segment.end_ms <= segment.start_ms:
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy đoạn phiên âm")
        deleted = deleted_at(context)
        if deleted:
            raise BusinessError(410, "AUDIO_EXPIRED", "Audio đã hết hạn lưu",
                                deletedAt=deleted.replace(tzinfo=timezone.utc).isoformat())
        recording, chunks = None, []
        if segment.source == "IMPORT":
            recording = await db.scalar(text("""SELECT object_key FROM recordings
                WHERE meeting_id=:m AND status='USED'"""), args)
        else:
            args.update(stream=segment.stream_id, start=segment.start_ms, end=segment.end_ms)
            chunks = (await db.execute(text("""SELECT object_key,start_ms,end_ms,size_bytes FROM audio_chunks
                WHERE meeting_id=:m AND stream_id=:stream AND start_ms<:end AND end_ms>:start
                ORDER BY start_ms,seq_from"""), args)).all()
        if not recording and not chunks:
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy âm thanh của đoạn")
        deadline = min((d for d in (context["audio_expires_at"], context["transcript_expires_at"]) if d),
                       default=None)
    return await asyncio.to_thread(clip, request.app.state.audio_store.objects, segment, chunks, recording, deadline)
