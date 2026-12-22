"""Hỏi đáp theo phiên âm, không lưu nội dung hội thoại (V15)."""
import asyncio
import math
from datetime import datetime, time, timedelta, timezone
from typing import Annotated
from uuid import UUID
from zoneinfo import ZoneInfo

from fastapi import APIRouter, Depends, Request, Response
from pydantic import BaseModel, StringConstraints
from sqlalchemy import text

from app.api.transcripts import check_view, meeting_context
from app.config import Settings, get_settings
from app.errors import BusinessError
from app.live.store import now
from app.qa import answer, excerpts
from app.security import Actor, current_actor
from app.summary.provider import Failure

router = APIRouter()
DAILY_LIMIT = 20


class Question(BaseModel):
    question: Annotated[str, StringConstraints(strip_whitespace=True, min_length=5, max_length=500)]


def usage_day(at, zone):
    local = at.replace(tzinfo=timezone.utc).astimezone(ZoneInfo(zone))
    reset = datetime.combine(local.date() + timedelta(days=1), time.min, local.tzinfo)
    return local.date(), math.ceil(reset.timestamp() - local.timestamp())


async def reserve(db, key, retry_after):
    # Khóa đúng một bộ đếm. UPDATE có điều kiện không phụ thuộc cờ FOUND_ROWS của MySQL.
    await db.execute(text("""INSERT INTO qa_usage (meeting_id,user_id,usage_date,question_count,updated_at)
        VALUES (:m,:u,:day,0,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE question_count=question_count"""), key)
    result = await db.execute(text("""UPDATE qa_usage SET question_count=question_count+1,updated_at=UTC_TIMESTAMP(6)
        WHERE meeting_id=:m AND user_id=:u AND usage_date=:day AND question_count<:cap"""),
        key | {"cap": DAILY_LIMIT})
    if not result.rowcount:
        raise BusinessError(429, "RATE_LIMITED", "Đã hết lượt hỏi trong ngày", retryAfterSeconds=retry_after)
    used = await db.scalar(text("""SELECT question_count FROM qa_usage
        WHERE meeting_id=:m AND user_id=:u AND usage_date=:day"""), key)
    return DAILY_LIMIT - used


async def refund(sessions, key):
    async with sessions.begin() as db:
        await db.execute(text("""UPDATE qa_usage SET question_count=question_count-1,updated_at=UTC_TIMESTAMP(6)
            WHERE meeting_id=:m AND user_id=:u AND usage_date=:day AND question_count>0"""), key)


@router.post("/api/v1/transcripts/{meetingId}/questions")
async def ask_question(meetingId: UUID, body: Question, request: Request, response: Response,
                       actor: Annotated[Actor, Depends(current_actor)], settings: Annotated[Settings, Depends(get_settings)]):
    response.headers["Cache-Control"] = "no-store"
    participant = await check_view(request, meetingId, actor)
    if participant["meetingStatus"] != "ENDED":
        raise BusinessError(409, "INVALID_STATE", "Chỉ hỏi đáp sau khi cuộc họp kết thúc")
    sessions = request.app.state.sessions
    mid = str(meetingId)
    async with sessions.begin() as db:
        context = await meeting_context(db, {"m": mid})
        if not context:
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy phiên âm")
        if context.status != "ENDED":
            raise BusinessError(409, "INVALID_STATE", "Cuộc họp chưa sẵn sàng")
        day, wait = usage_day(now(), context.timezone)
        key = dict(m=mid, u=str(actor.user_id), day=day)
        remaining = await reserve(db, key, wait)
        rows = await excerpts(db, mid, body.question, settings.qa_max_excerpts)
        config = template = None
        if rows:
            config = (await db.execute(text("SELECT * FROM ai_settings WHERE config_key='global'"))).mappings().first()
            template = (await db.execute(text("""SELECT content,output_schema FROM prompt_templates
                WHERE prompt_version='qa-v1' AND kind='QA'"""))).first()

    # Thả kết nối và khóa MySQL trước khi chờ nhà cung cấp.
    try:
        content, sources = await answer(settings, context, body.question, rows, config, template)
    except Failure as exc:
        if exc.reason == "LLM_MODE_UNAVAILABLE":
            raise BusinessError(409, exc.reason, "Chế độ LLM của cuộc họp không còn khả dụng") from None
        await refund(sessions, key)
        raise BusinessError(503, "LLM_UNAVAILABLE", "Dịch vụ hỏi đáp chưa sẵn sàng") from None
    except asyncio.CancelledError:
        await refund(sessions, key)
        raise
    return dict(answer=content, found=bool(sources), sources=sources, aiGenerated=True, remainingToday=remaining)
