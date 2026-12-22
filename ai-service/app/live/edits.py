"""UC-TRANS-04. Ghi thay đổi và lịch sử trong cùng giao dịch đã khóa cuộc họp."""
import json
from typing import Annotated
from uuid import UUID, uuid4

from pydantic import BaseModel, ConfigDict, Field, StringConstraints, model_validator
from sqlalchemy import text

from app.errors import BusinessError

GuestName = Annotated[str, StringConstraints(strip_whitespace=True, min_length=2, max_length=50)]
TranscriptText = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=5000)]


class Versioned(BaseModel):
    model_config = ConfigDict(extra="forbid")
    version: int = Field(strict=True, ge=0)

    def check_version(self, row):
        if not row:
            raise BusinessError(404, "NOT_FOUND", "Không tìm thấy đoạn hoặc nhãn người nói")
        if row.version != self.version:
            raise BusinessError(409, "CONCURRENT_UPDATE", "Dữ liệu đã thay đổi. Hãy tải lại phiên âm.")


class UpdateSegment(Versioned):
    text: TranscriptText | None = None
    speakerUserId: UUID | None = None
    speakerGuestName: GuestName | None = None

    @model_validator(mode="after")
    def validate_changes(self):
        if self.model_fields_set == {"version"} or any(getattr(self, k) is None for k in self.model_fields_set):
            raise ValueError("Cần gửi nội dung hoặc người nói mới")
        if self.speakerUserId and self.speakerGuestName:
            raise ValueError("Chỉ chọn một người nói")
        return self


class AssignSpeaker(Versioned):
    userId: UUID | None = None
    guestName: GuestName | None = None

    @model_validator(mode="after")
    def validate_speaker(self):
        if bool(self.userId) == bool(self.guestName):
            raise ValueError("Chọn một người tham gia hoặc nhập tên khách")
        return self


def speaker(kind, user, guest, label):
    if kind == "USER":
        return dict(kind=kind, userId=user)
    if kind == "GUEST":
        return dict(kind=kind, guestName=guest)
    return dict(kind=kind, label=label)


async def update_segment(db, args, body):
    row = (await db.execute(text("""SELECT text,speaker_kind,speaker_user_id,speaker_guest_name,speaker_label,version
        FROM transcript_segments WHERE meeting_id=:m AND id=:id AND status='FINAL' FOR UPDATE"""), args)).first()
    body.check_version(row)
    old = speaker(row.speaker_kind, row.speaker_user_id, row.speaker_guest_name, row.speaker_label)
    new = old
    if body.speakerUserId:
        new = dict(kind="USER", userId=str(body.speakerUserId))
    elif body.speakerGuestName:
        new = dict(kind="GUEST", guestName=body.speakerGuestName)
    changed = body.text is not None and body.text != row.text
    if not changed and old == new:
        return

    # Đổi người nói riêng thì tách đoạn khỏi nhãn. Giữ stream_id để vẫn nghe đúng audio.
    await db.execute(text("""UPDATE transcript_segments SET text=:value,speaker_kind=:kind,
        speaker_user_id=:user,speaker_guest_name=:guest,speaker_label=:label,
        edited=TRUE,version=version+1,updated_at=UTC_TIMESTAMP(6)
        WHERE meeting_id=:m AND id=:id"""), dict(args, value=body.text if changed else row.text,
        kind=new["kind"], user=new.get("userId"), guest=new.get("guestName"), label=new.get("label")))
    await db.execute(text("""INSERT INTO transcript_segment_edits
        (id,segment_id,old_text,new_text,old_speaker,new_speaker,edited_by,edited_at)
        VALUES (:edit,:id,:before,:after,:old,:new,:actor,UTC_TIMESTAMP(6))"""),
        dict(args, edit=str(uuid4()), before=row.text if changed else None, after=body.text if changed else None,
             old=json.dumps(old) if old != new else None, new=json.dumps(new) if old != new else None))


async def assign_speaker(db, args, body):
    row = (await db.execute(text("""SELECT version,assigned_user_id,guest_name FROM speaker_labels
        WHERE meeting_id=:m AND label=:label FOR UPDATE"""), args)).first()
    body.check_version(row)
    user = str(body.userId) if body.userId else None
    if (row.assigned_user_id, row.guest_name) == (user, body.guestName):
        return
    await db.execute(text("""UPDATE speaker_labels SET assigned_user_id=:user,guest_name=:guest,
        assigned_by=:actor,assigned_at=UTC_TIMESTAMP(6),updated_at=UTC_TIMESTAMP(6),version=version+1
        WHERE meeting_id=:m AND label=:label"""), dict(args, user=user, guest=body.guestName))
    # Tên hiển thị lấy từ nhãn. Đổi phiên bản để chặn sửa trên đoạn đang hiển thị tên cũ.
    await db.execute(text("""UPDATE transcript_segments SET version=version+1,updated_at=UTC_TIMESTAMP(6)
        WHERE meeting_id=:m AND speaker_label=:label AND speaker_kind='LABEL' AND status='FINAL'"""), args)
