"""UC-SUM-04. Chủ trì yêu cầu tạo lại tóm tắt qua meeting-service."""
from datetime import timezone
from uuid import UUID

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, StrictBool

from app.security import require_service
from app.summary.jobs import requeue

router = APIRouter()


class ReprocessRequest(BaseModel):
    requestedBy: UUID
    reextractTasks: StrictBool


@router.post("/internal/meetings/{meetingId}/reprocess", status_code=202,
             dependencies=[Depends(require_service("SVC_MEETING"))])
async def reprocess(meetingId: UUID, body: ReprocessRequest, request: Request):
    async with request.app.state.sessions.begin() as db:
        count, updated = await requeue(db, meetingId, body.requestedBy, body.reextractTasks)
    return dict(meetingId=meetingId, status="PENDING", attempt=0, reprocessCount=count,
                updatedAt=updated.replace(tzinfo=timezone.utc))
