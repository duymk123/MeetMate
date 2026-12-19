"""Đọc bù các đoạn đã chốt cho người vào SCR-11 muộn hoặc vừa nối lại."""
from datetime import timezone
from typing import Annotated
from uuid import UUID

import httpx
from fastapi import APIRouter, Depends, Query, Request
from sqlalchemy import bindparam, text

from app.errors import BusinessError
from app.live.protocol import AudioError
from app.live.store import now
from app.security import Actor, current_actor

router = APIRouter()


def to_segment(row, available):
    kind = row.speaker_kind
    if kind == "USER":
        speaker = dict(kind=kind, speakerKey=f"user:{row.speaker_user_id}", userId=row.speaker_user_id,
                       displayName=row.display_name or row.speaker_user_id)
    elif kind == "LABEL":
        speaker = dict(kind=kind, speakerKey=f"label:{row.speaker_label}", label=row.speaker_label,
                       displayName="Người nói " + row.speaker_label.removeprefix("SPEAKER_"))
    else:
        speaker = dict(kind=kind, speakerKey=f"guest:{row.speaker_guest_name}", displayName=row.speaker_guest_name)
    return dict(segmentId=row.id, startMs=row.start_ms, endMs=row.end_ms, speaker=speaker, text=row.text,
                confidence=float(row.confidence), edited=bool(row.edited), version=row.version, audioAvailable=available)


@router.get("/api/v1/transcripts/{meetingId}/segments")
async def list_segments(meetingId: UUID, request: Request, actor: Annotated[Actor, Depends(current_actor)],
                        fromMs: Annotated[int, Query(ge=0)] = 0, limit: Annotated[int, Query(ge=1, le=500)] = 200,
                        speakerKey: Annotated[list[str] | None, Query()] = None):
    try:
        participant = await request.app.state.meetings.participant(meetingId, actor.user_id)
        if participant["status"] not in {"INVITED", "JOINED", "LEFT"}:
            raise AudioError("FORBIDDEN")
    except AudioError:
        raise BusinessError(404, "NOT_FOUND", "Không tìm thấy cuộc họp") from None
    except (httpx.HTTPError, RuntimeError):
        raise BusinessError(503, "SERVICE_UNAVAILABLE", "Chưa kiểm tra được quyền xem") from None
    async with request.app.state.sessions() as db:
        args = dict(m=str(meetingId), start=fromMs, n=limit+1)
        context = (await db.execute(text("SELECT * FROM meeting_contexts WHERE meeting_id=:m"), args)).mappings().first()
        if context and (context["transcript_purged_at"] or
                        context["transcript_expires_at"] and context["transcript_expires_at"] <= now()):
            raise BusinessError(410, "TRANSCRIPT_EXPIRED", "Phiên âm đã hết hạn lưu")
        sql = """SELECT s.*, a.display_name FROM transcript_segments s LEFT JOIN audio_streams a ON a.id=s.stream_id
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
        audio_until = context and context["audio_expires_at"]
        available = bool(context and not context["audio_purged_at"] and (not audio_until or audio_until > now()))
        result = dict(meetingId=meetingId, segments=[to_segment(r, available) for r in rows],
                      hasMore=cursor is not None, nextFromMs=cursor)
        for field, key in (("audio_expires_at", "audioExpiresAt"), ("transcript_expires_at", "transcriptExpiresAt")):
            if context and context[field]:
                result[key] = context[field].replace(tzinfo=timezone.utc)
        return result
