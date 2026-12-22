"""Đọc PCM ngoài transaction, ghi phiên âm và trạng thái khúc trong cùng transaction."""
import asyncio
from itertools import groupby

from sqlalchemy import text

from app.live.playback import live_pcm
from app.recordings import pcm_batches
from app.live.segments import write_segments
from app.live.speech import Voices
from app.live.store import Chunk, Stream


async def transcribe(state, job):
    mode, mid = job["capture_mode"], job["meeting_id"]
    objects = state.audio_store.objects
    mixed = mode != "PER_DEVICE"
    async with state.sessions() as db:
        if mode == "IMPORT":
            recording = (await db.execute(text("""SELECT object_key FROM recordings
                WHERE id=:recording_id AND meeting_id=:meeting_id AND status='USED'"""), job)).one()
        else:
            rows = (await db.execute(text("""SELECT c.*,s.user_id,s.display_name FROM audio_chunks c
                JOIN audio_streams s ON s.id=c.stream_id WHERE c.meeting_id=:meeting_id
                AND (:mixed OR NOT c.transcribed) ORDER BY c.stream_id,c.start_ms"""),
                dict(meeting_id=mid, mixed=mixed))).all()
    result = []
    voices = Voices(allow_silence=mode == "IMPORT", live=False) if mixed else None

    async def recognize(stream, chunks, pcm):
        if not pcm:
            raise ValueError("Audio rỗng")
        combined = Chunk("", chunks[0].start, chunks[-1].end, pcm)
        # Không giữ speech.slot: việc này kéo dài nhiều phút, cuộc họp khác phải ra chữ được trong lúc đó.
        config = job.get("ai_config")
        options = {"model": config["stt_model"]} if config else {}
        words = await asyncio.to_thread(state.speech.recognize, [combined], voices, False, **options)
        result.append((stream, chunks, words))

    if mode == "IMPORT":
        stream = Stream(None, mid, None, "", mode, None, -1)
        batches = pcm_batches(objects, recording.object_key)
        start = 0
        try:
            while (pcm := await asyncio.to_thread(next, batches, None)) is not None:
                end = start + (len(pcm) + 31) // 32
                await recognize(stream, [Chunk("", start, end, b"")], pcm)
                start = end
        finally:
            batches.close()
        if not start:
            raise ValueError("Audio rỗng")
    else:
        for sid, group in groupby(rows, key=lambda r: r.stream_id):
            batch = []
            for row in group:
                stream = Stream(sid, mid, row.user_id, row.display_name, mode, None, -1)
                if batch and not mixed and (row.start_ms > batch[-1].end_ms or
                                             row.end_ms - batch[0].start_ms > 30000):
                    await read_batch(objects, stream, batch, recognize)
                    batch = []
                batch.append(row)
            await read_batch(objects, stream, batch, recognize)
    if mixed and result and not any(words for _, _, words in result):
        async with state.sessions() as db:
            if await db.scalar(text("SELECT 1 FROM transcript_segments WHERE meeting_id=:meeting_id LIMIT 1"), job):
                raise ValueError("Không nhận dạng được luồng trộn")
    return result


async def read_batch(objects, stream, batch, recognize):
    pcm = await asyncio.to_thread(live_pcm, objects, batch, batch[0].start_ms, batch[-1].end_ms)
    await recognize(stream, [Chunk(r.id, r.start_ms, r.end_ms, b"") for r in batch], pcm)


async def persist(db, job, result):
    labels = {}
    if result and job["capture_mode"] != "PER_DEVICE":
        # Phiên âm lại toàn luồng trộn thay cho nhãn tạm từng cửa sổ trực tiếp.
        await db.execute(text("""DELETE FROM transcript_segments WHERE meeting_id=:meeting_id
            AND source='LIVE' AND edited=FALSE"""), job)
        await db.execute(text("""DELETE FROM speaker_labels WHERE meeting_id=:meeting_id
            AND assigned_user_id IS NULL AND guest_name IS NULL AND NOT EXISTS
            (SELECT 1 FROM transcript_segments s WHERE s.meeting_id=:meeting_id
             AND s.speaker_label=speaker_labels.label)"""), job)
    for stream, chunks, words in result:
        await write_segments(db, stream, chunks, words, labels, "IMPORT" if not stream.id else "BACKFILL")
