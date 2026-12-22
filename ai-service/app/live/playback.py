"""Tạo WAV riêng cho đúng đoạn được cấp quyền, không trả URL của khúc PCM gốc."""
import asyncio
import io
import logging
import shutil
import subprocess
import tempfile
import wave
from contextlib import contextmanager
from datetime import datetime, timedelta, timezone
from uuid import uuid4

from minio.error import S3Error

from app.errors import BusinessError

log = logging.getLogger(__name__)
PREFIX = "playback/"
BYTES_PER_MS = 32  # 16 kHz, mono, PCM 16 bit


@contextmanager
def read_object(objects, key, **kwargs):
    response = objects.client.get_object(objects.bucket, key, **kwargs)
    try:
        yield response
    finally:
        response.close()
        response.release_conn()


def live_pcm(objects, chunks, start, end):
    # Chỗ mất khung giữ im lặng để không làm lệch mốc thời gian.
    pcm = bytearray((end - start) * BYTES_PER_MS)
    for chunk in chunks:
        left = max(start, chunk.start_ms)
        right = min(end, chunk.end_ms)
        offset = (left - chunk.start_ms) * BYTES_PER_MS
        length = min((right - left) * BYTES_PER_MS, chunk.size_bytes - offset)
        if length <= 0:
            continue
        with read_object(objects, chunk.object_key, offset=offset, length=length) as response:
            data = response.read()
        if len(data) != length:
            raise ValueError("Khúc PCM không đủ dữ liệu")
        pos = (left - start) * BYTES_PER_MS
        pcm[pos:pos+length] = data
    return pcm


def imported_pcm(objects, key, start, end):
    # File nhập có thể cần seek tới cuối để đọc chỉ mục MP4. Không đưa URL ký vào argv.
    with tempfile.TemporaryDirectory() as folder:
        path = folder + "/recording"
        with read_object(objects, key) as response, open(path, "wb") as target:
            shutil.copyfileobj(response, target)
        return subprocess.run([
            "ffmpeg", "-nostdin", "-loglevel", "error", "-protocol_whitelist", "file",
            "-format_whitelist", "wav,mp3,mov,matroska,webm",
            "-ss", str(start / 1000), "-i", path, "-t", str((end-start) / 1000),
            "-vn", "-ar", "16000", "-ac", "1", "-f", "s16le", "pipe:1",
        ], check=True, timeout=60, capture_output=True).stdout


def clip(objects, segment, chunks, recording, deadline, meeting_id=None):
    start, end = segment.start_ms, segment.end_ms
    try:
        pcm = (imported_pcm(objects, recording, start, end) if recording
               else live_pcm(objects, chunks, start, end))
        if not pcm:
            raise ValueError("Đoạn không có âm thanh")
        buffer = io.BytesIO()
        with wave.open(buffer, "wb") as output:
            output.setparams((1, 2, 16000, 0, "NONE", "NONE"))
            output.writeframes(pcm)
        size = buffer.tell()
        buffer.seek(0)
        issued = datetime.now(timezone.utc).replace(microsecond=0)
        expires = issued + timedelta(minutes=5)
        if deadline:
            expires = min(expires, deadline.replace(tzinfo=timezone.utc, microsecond=0))
        if expires <= issued:
            raise BusinessError(410, "AUDIO_EXPIRED", "Audio đã hết hạn lưu", deletedAt=expires.isoformat())
        folder = f"{PREFIX}{meeting_id}/" if meeting_id else PREFIX
        key = f"{folder}{int(expires.timestamp())}/{uuid4()}.wav"
        objects.client.put_object(objects.bucket, key, buffer, size, content_type="audio/wav")
        url = objects.signer.presigned_get_object(objects.bucket, key, expires=expires-issued,
            request_date=issued, response_headers={"response-cache-control": "private, no-store"})
        return dict(url=url, expiresAt=expires, contentType="audio/wav")
    except BusinessError:
        raise
    except S3Error as error:
        if error.code in {"NoSuchKey", "NoSuchObject"}:
            raise BusinessError(410, "AUDIO_EXPIRED", "Audio đã bị xóa") from None
    except Exception as error:
        log.warning("Không tạo được audio nghe lại (%s)", type(error).__name__)
    raise BusinessError(503, "SERVICE_UNAVAILABLE", "Không thể tải âm thanh lúc này")


def purge_clips(objects):
    # Mốc hết hạn nằm trong tên object, kể cả khi tiến trình khởi động lại.
    now = int(datetime.now(timezone.utc).timestamp())
    for obj in objects.client.list_objects(objects.bucket, prefix=PREFIX, recursive=True):
        # Đọc cả playback/<hạn>/... cũ và playback/<meetingId>/<hạn>/... mới.
        stamp = obj.object_name.split("/")[-2]
        if stamp.isdecimal() and int(stamp) <= now:
            objects.client.remove_object(objects.bucket, obj.object_name)


async def clean_playback(objects):
    while True:
        try:
            await asyncio.to_thread(purge_clips, objects)
        except Exception as error:
            log.warning("Chưa dọn được audio nghe lại (%s)", type(error).__name__)
        await asyncio.sleep(60)
