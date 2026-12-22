"""UC-TRANS-03. Chỉ tìm trên các đoạn còn hạn thuộc cuộc họp được xem."""
import re
import unicodedata
from datetime import timezone
from typing import Annotated
from uuid import UUID

import httpx
from fastapi import APIRouter, Depends, Query, Request
from sqlalchemy import bindparam, text

from app.api.transcripts import check_view, meeting_context, needs_names, participant_names, to_segment
from app.errors import BusinessError
from app.live.protocol import AudioError
from app.live.store import now
from app.security import Actor, current_actor

router = APIRouter(prefix="/api/v1/transcripts")
User = Annotated[Actor, Depends(current_actor)]
Keyword = Annotated[str, Query(min_length=2, max_length=100)]


def fold(value):
    letters = unicodedata.normalize("NFD", value.casefold().replace("đ", "d"))
    return "".join(ch for ch in letters if not unicodedata.combining(ch))


def keyword(q):
    value = unicodedata.normalize("NFC", q.strip())
    if len(value) < 2 or not fold(value):
        raise BusinessError(400, "VALIDATION_ERROR", "Từ khóa cần từ 2 đến 100 ký tự",
                            fieldErrors=[{"field": "q", "code": "VALIDATION_ERROR"}])
    return value


def highlights(value, needle):
    # Ánh xạ vị trí sau khi bỏ dấu về chỉ số Unicode của chuỗi gốc, kể cả dấu tổ hợp.
    offsets, parts = [], []
    for index, char in enumerate(value):
        part = fold(char)
        parts.append(part)
        offsets.extend([index] * len(part))
    offsets.append(len(value))
    normalized = "".join(parts)
    ranges = []
    cursor = 0
    while (start := normalized.find(needle, cursor)) >= 0:
        cursor = start + len(needle)
        if offsets[cursor] > offsets[start]:
            ranges.append({"start": offsets[start], "end": offsets[cursor]})
    return ranges


async def search_rows(db, ids, q, team=None):
    # ngram có thể bỏ từ dừng, dấu câu và từ ngắn. LIKE theo collation ai_ci
    # bổ sung các trường hợp này. Dấu tổ hợp được kiểm lại bằng fold.
    sql = """SELECT s.*, c.title, c.started_at, a.display_name, l.assigned_user_id, l.guest_name
        FROM transcript_segments s JOIN meeting_contexts c ON c.meeting_id=s.meeting_id
        LEFT JOIN audio_streams a ON a.id=s.stream_id AND a.meeting_id=s.meeting_id
            AND a.user_id=s.speaker_user_id
        LEFT JOIN speaker_labels l ON l.meeting_id=s.meeting_id AND l.label=s.speaker_label
        WHERE s.meeting_id IN :ids AND s.status='FINAL' AND c.status='ENDED'
            AND c.transcript_purged_at IS NULL
            AND (c.transcript_expires_at IS NULL OR c.transcript_expires_at>:at)
            AND (MATCH(s.text) AGAINST (:terms IN BOOLEAN MODE)
                 OR s.text COLLATE utf8mb4_0900_ai_ci LIKE :q ESCAPE '!'
                 OR REGEXP_LIKE(s.text, :marks))"""
    literal = fold(q).replace("!", "!!").replace("%", "!%").replace("_", "!_")
    args = dict(ids=ids, at=now(), q=f"%{literal}%", terms=" ".join(re.findall(r"[^\W_]+", q)), marks="[\u0300-\u036f]")
    if team is not None:
        sql += " AND c.team_id=:team"
        args["team"] = str(team)
    sql += " ORDER BY c.started_at DESC,s.meeting_id,s.start_ms,s.id"
    query = text(sql).bindparams(bindparam("ids", expanding=True))
    needle = fold(q)
    result = await db.stream(query, args, execution_options={"yield_per": 200})
    async for row in result:
        ranges = highlights(row.text, needle)
        if ranges:
            yield row, ranges


async def matches_for(request, meeting, hits):
    names = await participant_names(request, meeting) if any(
        needs_names(r) for r, _ in hits) else {}
    return [dict(segmentId=row.id, startMs=row.start_ms, speaker=to_segment(row, False, names)["speaker"],
                 text=row.text, highlights=ranges) for row, ranges in hits]


@router.get("/{meetingId}/search")
async def search_meeting(meetingId: UUID, q: Keyword, request: Request, actor: User):
    q = keyword(q)
    await check_view(request, meetingId, actor)
    hits = []
    total = 0
    async with request.app.state.sessions() as db:
        context = await meeting_context(db, {"m": str(meetingId)})
        if context and context["status"] != "ENDED":
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy phiên âm đã kết thúc")
        async for row, ranges in search_rows(db, [str(meetingId)], q):
            total += 1
            if total <= 500:
                hits.append((row, ranges))
    return dict(total=total, matches=await matches_for(request, meetingId, hits))


@router.get("/search")
async def search_team(teamId: UUID, q: Keyword, request: Request, actor: User,
                      page: Annotated[int, Query(ge=0)] = 0, size: Annotated[int, Query(ge=1, le=50)] = 20):
    q = keyword(q)
    try:
        ids = await request.app.state.meetings.viewable(teamId, actor.user_id)
    except (httpx.HTTPError, AudioError, RuntimeError, ValueError, KeyError, TypeError):
        raise BusinessError(503, "MEETING_SERVICE_UNAVAILABLE", "Chưa kiểm tra được quyền xem") from None

    groups = []
    total, previous = 0, None
    if ids:
        async with request.app.state.sessions() as db:
            async for row, ranges in search_rows(db, ids, q, teamId):
                if previous != row.meeting_id:
                    previous = row.meeting_id
                    total += 1
                    if page * size < total <= (page + 1) * size:
                        groups.append(dict(meetingId=previous, title=row.title,
                                           startedAt=row.started_at.replace(tzinfo=timezone.utc), total=0, matches=[]))
                if groups and groups[-1]["meetingId"] == previous:
                    group = groups[-1]
                    group["total"] += 1
                    if group["total"] <= 5:
                        group["matches"].append((row, ranges))
    for group in groups:
        group["matches"] = await matches_for(request, UUID(group["meetingId"]), group["matches"])
    return dict(content=groups, page=dict(size=size, number=page, totalElements=total,
                                          totalPages=(total + size - 1) // size))
