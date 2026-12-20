"""UC-SUM-04 A1: chủ trì yêu cầu chạy lại qua meeting-service."""
from datetime import timezone
from uuid import UUID

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, StrictBool
from sqlalchemy import text

from app.errors import BusinessError
from app.live.store import now
from app.security import require_service
from app.summary.jobs import transition

router = APIRouter()


class ReprocessRequest(BaseModel):
    requestedBy: UUID
    reextractTasks: StrictBool


@router.post("/internal/meetings/{meetingId}/reprocess", status_code=202,
             dependencies=[Depends(require_service("SVC_MEETING"))])
async def reprocess(meetingId: UUID, body: ReprocessRequest, request: Request):
    params = {"m": str(meetingId)}
    async with request.app.state.sessions.begin() as db:
        context = (await db.execute(text("""SELECT host_id,status,transcript_purged_at,transcript_expires_at
            FROM meeting_contexts WHERE meeting_id=:m FOR UPDATE"""), params)).mappings().first()
        if not context or context["status"] != "ENDED" or context["host_id"] != str(body.requestedBy):
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy cuộc họp")
        job = (await db.execute(text("""SELECT * FROM processing_jobs
            WHERE meeting_id=:m FOR UPDATE"""), params)).mappings().first()
        if not job:
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy tiến trình xử lý")
        if job["status"] not in ("COMPLETED", "FAILED"):
            raise BusinessError(409, "PROCESSING_IN_PROGRESS", "Cuộc họp đang được xử lý")
        if job["reprocess_count"] >= 5:
            raise BusinessError(409, "REPROCESS_LIMIT_REACHED", "Đã tạo lại đủ 5 lần")
        if context["transcript_purged_at"] or (context["transcript_expires_at"] and
                                                context["transcript_expires_at"] <= now()):
            raise BusinessError(410, "TRANSCRIPT_EXPIRED", "Phiên âm đã hết hạn")
        count = job["reprocess_count"] + 1
        await db.execute(text("""UPDATE processing_jobs SET generation=generation+1, reprocess_count=:count,
            reextract_tasks=:tasks,started_at=NULL,transcription_progress=NULL WHERE meeting_id=:m"""),
            dict(m=str(meetingId), count=count, tasks=body.reextractTasks))
        await transition(db, dict(job, reprocess_count=count), "PENDING")
        updated = await db.scalar(text("SELECT updated_at FROM processing_jobs WHERE meeting_id=:m"), params)
    return dict(meetingId=meetingId, status="PENDING", attempt=0, reprocessCount=count,
                updatedAt=updated.replace(tzinfo=timezone.utc))
