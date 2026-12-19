"""Giao thức audio PCM 16 kHz mono. Thời gian luôn tính từ lúc bắt đầu họp."""
import struct
from dataclasses import dataclass
from uuid import UUID

from pydantic import BaseModel, Field, StrictInt, ValidationError
from typing import Literal

CLOSE_CODES = {"UNAUTHORIZED": 4401, "FORBIDDEN": 4403, "CONSENT_REQUIRED": 4409,
               "INVALID_STATE": 4409, "AUDIO_SOURCE_NOT_ALLOWED": 4409, "MEETING_ENDED": 4410,
               "DUPLICATE_STREAM": 4429, "AI_SERVICE_UNAVAILABLE": 4503}


class AudioError(Exception):
    def __init__(self, reason: str):
        super().__init__(reason)
        self.reason = reason
        self.code = CLOSE_CODES[reason]


class AuthFrame(BaseModel):
    type: Literal["auth"]
    accessToken: str = Field(min_length=1, max_length=16384)
    clientSessionId: UUID
    resumeFromSeq: StrictInt = Field(ge=0, le=2**32)


def auth_frame(raw: str | None) -> AuthFrame:
    try:
        return AuthFrame.model_validate_json(raw or "")
    except ValidationError:
        raise AudioError("UNAUTHORIZED") from None


@dataclass(frozen=True)
class Frame:
    seq: int
    start: int
    pcm: bytes

    @property
    def end(self) -> int:
        return self.start + (len(self.pcm) + 31) // 32

    @classmethod
    def parse(cls, raw: bytes):
        if not 12 < len(raw) <= 6412 or len(raw) % 2:
            raise AudioError("INVALID_STATE")
        seq, start = struct.unpack_from(">Iq", raw)
        if start < 0 or start > 2**63 - 202:
            raise AudioError("INVALID_STATE")
        return cls(seq, start, raw[12:])


def validate_access(participant: dict, *, opening: bool) -> None:
    if participant["status"] == "REMOVED":
        raise AudioError("FORBIDDEN")
    if participant["meetingStatus"] == "ENDED":
        raise AudioError("MEETING_ENDED")
    allowed = {"LIVE"} if opening else {"LIVE", "PAUSED"}
    if participant["meetingStatus"] not in allowed or participant["status"] != "JOINED":
        raise AudioError("INVALID_STATE")
    if participant["consentValid"] is not True:
        raise AudioError("CONSENT_REQUIRED")
    if participant["sendsAudio"] is not True:
        raise AudioError("AUDIO_SOURCE_NOT_ALLOWED")
