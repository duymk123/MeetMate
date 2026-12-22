"""Khóa theo cuộc họp trước khi đổi luồng hoặc chốt khúc audio."""
import asyncio
import io
from dataclasses import dataclass
from datetime import datetime, timezone
from uuid import UUID, uuid4

from minio import Minio
from sqlalchemy import text
from urllib3 import PoolManager, Timeout

from app.live.protocol import AudioError, Frame


def utc(value: str) -> datetime:
    return datetime.fromisoformat(value.replace("Z", "+00:00")).astimezone(timezone.utc).replace(tzinfo=None)


def now():
    return datetime.now(timezone.utc).replace(tzinfo=None)


@dataclass(frozen=True)
class Stream:
    id: str
    meeting: str
    user: str
    name: str
    mode: str
    opened: datetime
    ack: int
    stt_model: str | None = None


@dataclass(frozen=True)
class Chunk:
    id: str
    start: int
    end: int
    pcm: bytes


class AudioObjects:
    def __init__(self, settings):
        endpoint = settings.minio_endpoint
        self.bucket = settings.minio_audio_bucket
        public = (settings.minio_public_endpoint or endpoint).rstrip("/")
        # Ký trực tiếp bằng host desktop truy cập. Đổi host sau khi ký làm sai chữ ký.
        self.signer = Minio(public.removeprefix("https://").removeprefix("http://"),
                            access_key=settings.minio_access_key, secret_key=settings.minio_secret_key,
                            secure=public.startswith("https://"), region="us-east-1")
        self.client = Minio(endpoint.removeprefix("https://").removeprefix("http://"),
                            access_key=settings.minio_access_key, secret_key=settings.minio_secret_key,
                            secure=endpoint.startswith("https://"),
                            http_client=PoolManager(timeout=Timeout(connect=2, read=4), retries=False))

    async def put(self, key, pcm):
        for delay in (0, 0.25, 1):
            await asyncio.sleep(delay)
            try:
                await asyncio.to_thread(self.client.put_object, self.bucket, key, io.BytesIO(pcm),
                                        len(pcm), content_type="application/octet-stream")
                return
            except Exception:
                if delay == 1:
                    raise AudioError("AI_SERVICE_UNAVAILABLE") from None


async def snapshot(db, event, version):
    await db.execute(text("""
        INSERT INTO meeting_contexts (meeting_id,meeting_version,team_id,host_id,title,timezone,
          capture_mode,llm_mode,status,started_at,created_at,updated_at)
        VALUES (:meeting,:version,:team,:host,:title,:zone,:mode,:llm,'LIVE',:started,:at,:at)
        ON DUPLICATE KEY UPDATE meeting_id=meeting_id
        """), dict(meeting=event["meetingId"], version=version, team=event["teamId"], host=event["hostId"],
                    title=event["title"], zone=event["timezone"], mode=event["captureMode"],
                    llm=event["llmMode"], started=utc(event["startedAt"]), at=now()))


async def locked_context(db, meeting, *, shared=False):
    lock = "FOR SHARE" if shared else "FOR UPDATE"
    return (await db.execute(text(f"SELECT * FROM meeting_contexts WHERE meeting_id=:m {lock}"),
                             {"m": meeting})).mappings().one()


async def boundaries(db, meeting):
    return (await db.execute(text("""
        SELECT offset_ms,state FROM audio_state_boundaries WHERE meeting_id=:m ORDER BY meeting_version
        """), {"m": meeting})).all()


def captured_part(frame, changes):
    state = "LIVE"
    for offset, next_state in changes:
        if frame.start < offset:
            if frame.end > offset and next_state != "LIVE":
                return Frame(frame.seq, frame.start, frame.pcm[:(offset - frame.start) * 32]) if state == "LIVE" else None
            break
        state = next_state
    return frame if state == "LIVE" else None


class AudioStore:
    def __init__(self, sessions, objects):
        self.sessions = sessions
        self.objects = objects

    async def open(self, detail, user, client_session):
        meeting = detail["meetingId"]
        name = next((p["displayName"] for p in detail.get("participants", []) if p["userId"] == user), None)
        if not name:
            raise AudioError("AI_SERVICE_UNAVAILABLE")
        async with self.sessions.begin() as db:
            await snapshot(db, detail, 0)
            context = await locked_context(db, meeting)
            if context["status"] != "LIVE":
                raise AudioError("MEETING_ENDED" if context["status"] == "ENDED" else "INVALID_STATE")
            at = now()
            args = dict(m=meeting, u=user, c=client_session, at=at, name=name, id=str(uuid4()))
            # Luồng cũ nhận 4429 ngay cả khi nối lại cùng clientSessionId ở tiến trình khác.
            await db.execute(text("""UPDATE audio_streams SET status='CLOSED',closed_at=:at,close_code=4429,
                updated_at=:at WHERE meeting_id=:m AND user_id=:u AND status='OPEN'"""), args)
            await db.execute(text("""INSERT INTO audio_streams
                (id,meeting_id,user_id,display_name,client_session_id,status,opened_at,created_at,updated_at)
                VALUES (:id,:m,:u,:name,:c,'OPEN',:at,:at,:at)
                ON DUPLICATE KEY UPDATE status='OPEN',opened_at=:at,updated_at=:at,display_name=:name,
                closed_at=NULL,close_code=NULL"""), args)
            row = (await db.execute(text("""SELECT id,last_acked_seq FROM audio_streams
                  WHERE meeting_id=:m AND user_id=:u AND client_session_id=:c"""), args)).one()
            model = await db.scalar(text("SELECT stt_model FROM ai_settings WHERE config_key='global'"))
            return Stream(row.id, meeting, user, name, context["capture_mode"], at, row.last_acked_seq, model)

    async def state(self, db, stream):
        row = (await db.execute(text("""SELECT opened_at,status,close_code,last_acked_seq FROM audio_streams
            WHERE id=:id FOR UPDATE"""), {"id": stream.id})).one()
        if row.opened_at != stream.opened or row.close_code == 4429:
            raise AudioError("DUPLICATE_STREAM")
        # Khi kết thúc, socket hiện tại còn được ghi phần PCM đã thu trước endedAt.
        if row.status == "CLOSED" and row.close_code != 4410:
            raise AudioError("FORBIDDEN" if row.close_code == 4403 else "INVALID_STATE")
        return row.last_acked_seq

    async def check(self, stream):
        async with self.sessions.begin() as db:
            context = await locked_context(db, stream.meeting, shared=True)
            await self.state(db, stream)
            return context["status"]

    async def close(self, stream, code):
        async with self.sessions.begin() as db:
            await db.execute(text("""UPDATE audio_streams SET status='CLOSED',closed_at=:at,
                close_code=:code,updated_at=:at WHERE id=:id AND opened_at=:opened AND status='OPEN'"""),
                             dict(at=now(), code=code, id=stream.id, opened=stream.opened))

    async def save(self, stream, frames):
        chunks = []
        async with self.sessions.begin() as db:
            context = await locked_context(db, stream.meeting, shared=True)
            ack = await self.state(db, stream)
            if context["status"] == "ENDED":
                if context["audio_purged_at"] or (context["audio_expires_at"] and context["audio_expires_at"] <= now()):
                    return ack, []
                stage = await db.scalar(text("SELECT status FROM processing_jobs WHERE meeting_id=:m"),
                                        {"m": stream.meeting})
                if stage and stage != "PENDING":
                    return ack, []
            changes = await boundaries(db, stream.meeting)
            groups = []
            for f in frames:
                if f.seq <= ack:
                    continue
                f = captured_part(f, changes)
                if f is None:
                    continue
                if not groups or f.seq != groups[-1][-1].seq + 1 or abs(f.start - groups[-1][-1].end) > 1:
                    groups.append([])
                groups[-1].append(f)
                ack = f.seq
            for group in groups:
                first, last = group[0], group[-1]
                pcm = b"".join(f.pcm for f in group)
                chunk = Chunk(str(uuid4()), first.start, last.end, pcm)
                key = f"audio/{stream.meeting}/{stream.id}/{first.seq}.pcm"
                await self.objects.put(key, pcm)
                await db.execute(text("""INSERT INTO audio_chunks
                    (id,stream_id,meeting_id,seq_from,seq_to,start_ms,end_ms,object_key,size_bytes,created_at)
                    VALUES (:id,:stream,:meeting,:first,:last,:start,:end,:key,:size,:at)"""),
                    dict(id=chunk.id, stream=stream.id, meeting=stream.meeting, first=first.seq, last=last.seq,
                         start=chunk.start, end=chunk.end, key=key, size=len(pcm), at=now()))
                chunks.append(chunk)
            if chunks:
                await db.execute(text("""UPDATE audio_streams SET last_acked_seq=:ack,last_frame_at=:at,
                        updated_at=:at WHERE id=:id"""), dict(ack=ack, at=now(), id=stream.id))
        return ack, chunks
