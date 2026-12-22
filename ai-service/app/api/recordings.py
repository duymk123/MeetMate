"""NAM-14. Phiên tải thuộc một người trong một nhóm, recordingId cũng là uploadId."""
import asyncio
import logging
from datetime import timezone
from typing import Annotated
from uuid import UUID, uuid4

import httpx
from fastapi import APIRouter, Depends, Path, Request, Response
from pydantic import BaseModel, Field, StrictInt
from sqlalchemy import text

from app.errors import BusinessError
from app.live.store import now
from app.recordings import MAX_BYTES, MIME, PART_SIZE, invalid
from app.security import Actor, current_actor, require_service

router = APIRouter()
User = Annotated[Actor, Depends(current_actor)]
UPLOADS = "/api/v1/recordings/uploads"
log = logging.getLogger(__name__)


class CreateUpload(BaseModel):
    teamId: UUID
    fileName: str = Field(min_length=1, max_length=255)
    sizeBytes: StrictInt
    contentType: str


def not_found():
    return BusinessError(404, "NOT_FOUND", "Không tìm thấy bản ghi")


async def check_member(state, team, user):
    try:
        tokens = state.meetings.tokens
        for attempt in range(2):
            token = await tokens.get_token()
            response = await state.teams.get(f"/internal/teams/{team}/members/{user}",
                                             headers={"Authorization": f"Bearer {token}"})
            if response.status_code == 401 and not attempt:
                tokens.invalidate()
                continue
            if response.status_code == 404:
                raise not_found()
            response.raise_for_status()
            info = response.json()
            if info["userId"] != str(user) or info["teamId"] != str(team):
                raise not_found()
            return
    except (httpx.HTTPError, ValueError, KeyError, TypeError, RuntimeError):
        raise BusinessError(503, "SERVICE_UNAVAILABLE", "Không kiểm tra được thành viên nhóm") from None


async def owned(db, uid, owner, *, lock=False):
    sql = "SELECT * FROM recordings WHERE id=:id AND owner_id=:owner" + (" FOR UPDATE" if lock else "")
    row = (await db.execute(text(sql), dict(id=str(uid), owner=str(owner)))).first()
    if not row:
        raise not_found()
    return row


def ensure_active(row):
    if row.failure_code == "UPLOAD_EXPIRED" or (row.status in ("UPLOADING", "PROCESSING")
                                                and row.upload_expires_at <= now()):
        raise BusinessError(410, "UPLOAD_EXPIRED", "Phiên tải lên đã hết hạn")


async def parts(db, uid):
    return (await db.execute(text("""SELECT part_number,etag FROM recording_upload_parts
        WHERE recording_id=:id ORDER BY part_number"""), {"id": str(uid)})).all()


def upload_view(row, received):
    ready = row.status in ("READY", "USED")
    return dict(uploadId=row.id, status="READY" if ready else row.status, partSizeBytes=row.part_size_bytes,
                totalParts=row.total_parts, receivedParts=[part.part_number for part in received],
                expiresAt=row.upload_expires_at.replace(tzinfo=timezone.utc), recordingId=row.id if ready else None)


def recording_view(row):
    if row.status not in ("READY", "USED"):
        raise not_found()
    return dict(recordingId=row.id, ownerId=row.owner_id, teamId=row.team_id, status=row.status,
                durationSeconds=row.duration_seconds, sizeBytes=row.size_bytes, format=row.format,
                meetingId=row.meeting_id)


@router.post(UPLOADS, status_code=201)
async def create_upload(body: CreateUpload, request: Request, actor: User):
    state = request.app.state
    extension = body.fileName.rpartition(".")[2].lower()
    if "." not in body.fileName or body.contentType not in MIME.get(extension, ()):
        raise invalid("UNSUPPORTED_FORMAT")
    if body.sizeBytes > MAX_BYTES:
        raise invalid("TOO_LARGE")
    if body.sizeBytes < 1:
        raise invalid("UNREADABLE")
    await check_member(state, body.teamId, actor.user_id)
    uid = str(uuid4())
    key = f"recordings/{uid}/audio.{extension}"
    upload = await state.recordings.start(key, body.contentType)
    try:
        async with state.sessions.begin() as db:
            await db.execute(text("""INSERT INTO recordings (id,owner_id,team_id,file_name,content_type,format,
                size_bytes,object_key,minio_upload_id,part_size_bytes,total_parts,upload_expires_at,created_at,updated_at)
                VALUES (:id,:owner,:team,:name,:mime,:format,:size,:key,:upload,:part,:total,
                UTC_TIMESTAMP(6)+INTERVAL 24 HOUR,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))"""),
                dict(id=uid, owner=str(actor.user_id), team=str(body.teamId), name=body.fileName,
                     mime=body.contentType, format=extension, size=body.sizeBytes, key=key, upload=upload,
                     part=PART_SIZE, total=(body.sizeBytes + PART_SIZE - 1) // PART_SIZE))
            return upload_view(await owned(db, uid, actor.user_id), [])
    except Exception:
        await state.recordings.abort(key, upload)
        raise


@router.get(UPLOADS + "/{uploadId}")
async def get_upload(uploadId: UUID, request: Request, actor: User):
    async with request.app.state.sessions() as db:
        row = await owned(db, uploadId, actor.user_id)
        ensure_active(row)
        return upload_view(row, await parts(db, row.id))


@router.put(UPLOADS + "/{uploadId}/parts/{partNumber}", status_code=204)
async def upload_part(uploadId: UUID, partNumber: Annotated[int, Path(ge=1, le=10000)], request: Request, actor: User):
    state = request.app.state
    if request.headers.get("content-type", "").split(";")[0].lower() != "application/octet-stream":
        raise BusinessError(400, "VALIDATION_ERROR", "Phần tải lên cần ở dạng nhị phân")
    data = bytearray()
    async for block in request.stream():
        if len(data) + len(block) > PART_SIZE:
            raise BusinessError(400, "VALIDATION_ERROR", "Phần quá lớn")
        data.extend(block)
    # Khóa đến khi lưu ETag để không bị lệch với MinIO nếu gửi lại cùng phần hoặc ghép đồng thời.
    async with state.sessions.begin() as db:
        row = await owned(db, uploadId, actor.user_id, lock=True)
        ensure_active(row)
        if row.status != "UPLOADING":
            raise BusinessError(409, "INVALID_STATE", "Phiên không còn nhận dữ liệu")
        expected = min(row.part_size_bytes, row.size_bytes - (partNumber - 1) * row.part_size_bytes)
        if partNumber > row.total_parts or len(data) != expected:
            raise BusinessError(400, "VALIDATION_ERROR", "Sai số thứ tự hoặc kích thước phần")
        etag = await state.recordings.part(row, partNumber, bytes(data))
        await db.execute(text("""INSERT INTO recording_upload_parts (recording_id,part_number,etag,size_bytes,received_at)
            VALUES (:id,:part,:etag,:size,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE
            etag=:etag,size_bytes=:size,received_at=UTC_TIMESTAMP(6)"""),
            dict(id=row.id, part=partNumber, etag=etag, size=len(data)))
    return Response(status_code=204, headers={"ETag": etag})


async def discard(db, store, row, reason):
    if row.minio_upload_id:
        await store.abort(row.object_key, row.minio_upload_id)
    await store.remove(row.object_key)
    await db.execute(text("DELETE FROM recording_upload_parts WHERE recording_id=:id"), dict(id=row.id))
    await db.execute(text("""UPDATE recordings SET status='FAILED',failure_code=:reason,minio_upload_id=NULL,
        updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id"""), dict(id=row.id, reason=reason))


@router.post(UPLOADS + "/{uploadId}/complete")
async def complete_upload(uploadId: UUID, request: Request, actor: User):
    state = request.app.state
    async with state.sessions.begin() as db:
        row = await owned(db, uploadId, actor.user_id, lock=True)
        ensure_active(row)
        if row.status == "UPLOADING":
            received = await parts(db, row.id)
            missing = sorted(set(range(1, row.total_parts + 1)) - {p.part_number for p in received})
            if missing:
                raise BusinessError(400, "UPLOAD_INCOMPLETE", "Chưa nhận đủ file", missingParts=missing)
            await state.recordings.merge(row, received)
            await db.execute(text("""UPDATE recordings SET status='PROCESSING',minio_upload_id=NULL,
                updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id"""), dict(id=row.id))
        elif row.status == "FAILED":
            raise invalid(row.failure_code)
        elif row.status != "PROCESSING":
            return recording_view(row)

    # Không giữ kết nối MySQL khi giải mã. Gọi lại complete sau gián đoạn tiếp tục từ PROCESSING.
    try:
        seconds = await state.recordings.inspect(row)
        failure = None
    except BusinessError as exc:
        if exc.code != "INVALID_AUDIO_FILE":
            raise
        failure = exc.extra["reason"]
    async with state.sessions.begin() as db:
        row = await owned(db, uploadId, actor.user_id, lock=True)
        ensure_active(row)
        if row.status == "FAILED":
            raise invalid(row.failure_code)
        if row.status != "PROCESSING":
            return recording_view(row)
        if failure:
            await discard(db, state.recordings, row, failure)
        else:
            await db.execute(text("""UPDATE recordings SET status='READY',duration_seconds=:seconds,
                updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=:id"""), dict(id=row.id, seconds=seconds))
            return recording_view(await owned(db, row.id, actor.user_id))
    raise invalid(failure)


@router.get("/internal/recordings/{recordingId}", dependencies=[Depends(require_service("SVC_MEETING"))])
async def get_recording(recordingId: UUID, userId: UUID, request: Request):
    async with request.app.state.sessions() as db:
        return recording_view(await owned(db, recordingId, userId))


async def expire_uploads(state):
    async with state.sessions() as db:
        rows = (await db.execute(text("""SELECT id,owner_id FROM recordings WHERE status IN ('UPLOADING','PROCESSING')
            AND upload_expires_at<=UTC_TIMESTAMP(6) ORDER BY upload_expires_at LIMIT 100"""))).all()
    for item in rows:
        async with state.sessions.begin() as db:
            row = await owned(db, item.id, item.owner_id, lock=True)
            if row.status in ("UPLOADING", "PROCESSING"):
                await discard(db, state.recordings, row, "UPLOAD_EXPIRED")


async def cleanup_loop(state):
    while True:
        try:
            await expire_uploads(state)
        except Exception as exc:
            log.warning("Chưa dọn được phiên tải hết hạn (%s)", type(exc).__name__)
        await asyncio.sleep(60)
