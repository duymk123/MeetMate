"""UC-MEET-10. Multipart MinIO và kiểm audio sau khi ghép, không dùng tên file làm đường dẫn."""
import asyncio
import math
import shutil
import tempfile
from itertools import chain

import av
from minio.datatypes import Part
from minio.error import MinioException, S3Error
from urllib3.exceptions import HTTPError

from app.errors import BusinessError
from app.live.playback import read_object

DECODE_OPTIONS = {"format_whitelist": "wav,mp3,mov,matroska,webm", "protocol_whitelist": "file"}
MAX_BYTES = 500 * 1024 * 1024
PART_SIZE = 8 * 1024 * 1024
MAX_SECONDS = 4 * 3600
MIME = {"wav": ("audio/wav", "audio/x-wav"), "mp3": ("audio/mpeg",),
        "webm": ("audio/webm",), "m4a": ("audio/mp4", "audio/x-m4a")}


def invalid(reason):
    return BusinessError(400, "INVALID_AUDIO_FILE", "File ghi âm không hợp lệ", reason=reason)


def inspect_audio(source, extension):
    """Giải mã đến cuối để không tin thời lượng trong header, kể cả WebM thiếu chỉ mục."""
    try:
        with av.open(source, options=DECODE_OPTIONS.copy()) as media:
            if extension not in media.format.name.split(",") and not (
                    extension == "m4a" and "mov" in media.format.name.split(",")):
                raise invalid("UNSUPPORTED_FORMAT")
            if not media.streams.audio:
                raise invalid("UNREADABLE")
            seconds = 0.0
            for frame in media.decode(audio=0):
                if frame.is_corrupt or not frame.sample_rate:
                    raise invalid("UNREADABLE")
                seconds += frame.samples / frame.sample_rate
                if seconds > MAX_SECONDS + 1e-5:
                    raise invalid("TOO_LONG")
            if not seconds:
                raise invalid("UNREADABLE")
            return max(1, math.ceil(seconds - 1e-5))
    except (av.FFmpegError, ValueError, EOFError):
        raise invalid("UNREADABLE") from None


class RecordingStore:
    """Cô lập API multipart cấp thấp của minio 7.2.15. Các thao tác SDK chạy ngoài event loop."""
    def __init__(self, objects):
        self.objects = objects
        self.client = objects.client
        self.bucket = objects.bucket

    async def call(self, fn, *args):
        try:
            return await asyncio.to_thread(fn, *args)
        except (MinioException, HTTPError, OSError):
            raise BusinessError(503, "SERVICE_UNAVAILABLE", "Chưa truy cập được kho ghi âm") from None

    async def start(self, key, mime):
        return await self.call(self.client._create_multipart_upload, self.bucket, key, {"Content-Type": mime})

    async def part(self, row, number, data):
        return await self.call(self.client._upload_part, self.bucket, row.object_key, data, None,
                               row.minio_upload_id, number)

    def _merge(self, row, parts):
        try:
            self.client._complete_multipart_upload(self.bucket, row.object_key, row.minio_upload_id,
                                                  [Part(p.part_number, p.etag) for p in parts])
        except S3Error as exc:
            # MinIO có thể đã ghép xong trước khi giao dịch MySQL kịp commit.
            if exc.code != "NoSuchUpload" or self.client.stat_object(self.bucket, row.object_key).size != row.size_bytes:
                raise

    async def merge(self, row, parts):
        await self.call(self._merge, row, parts)

    def _inspect(self, row):
        with tempfile.TemporaryFile() as source:
            with read_object(self.objects, row.object_key) as response:
                shutil.copyfileobj(response, source, length=1024 * 1024)
            if source.tell() != row.size_bytes:
                raise invalid("UNREADABLE")
            source.seek(0)
            return inspect_audio(source, row.format)

    async def inspect(self, row):
        return await self.call(self._inspect, row)

    async def abort(self, key, upload):
        def cancel():
            try:
                self.client._abort_multipart_upload(self.bucket, key, upload)
            except S3Error as exc:
                if exc.code != "NoSuchUpload":
                    raise
        await self.call(cancel)

    async def remove(self, key):
        await self.call(self.client.remove_object, self.bucket, key)


def pcm_batches(objects, key):
    """Đọc MinIO một lần. Chỉ giữ tối đa một phút PCM 16 kHz mono cho mỗi lượt suy luận."""
    with tempfile.TemporaryFile() as source:
        with read_object(objects, key) as response:
            shutil.copyfileobj(response, source, length=1024 * 1024)
        source.seek(0)
        with av.open(source, options=DECODE_OPTIONS.copy()) as media:
            converter = av.AudioResampler(format="s16", layout="mono", rate=16000)
            pending = bytearray()
            limit = 60 * 32000
            for frame in chain(media.decode(audio=0), [None]):
                for chunk in converter.resample(frame):
                    pending.extend(chunk.to_ndarray().tobytes())
                    while len(pending) >= limit:
                        yield bytes(pending[:limit])
                        del pending[:limit]
            if pending:
                yield bytes(pending)
