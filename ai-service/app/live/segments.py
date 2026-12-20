from datetime import datetime, timezone
from difflib import SequenceMatcher
from uuid import UUID, uuid4

from sqlalchemy import bindparam, text

from app.live.store import locked_context, now
from app.messaging import outbox, topics


def similar(a, b):
    def normalize(value):
        return " ".join("".join(c if c.isalnum() else " " for c in value.casefold()).split())
    return SequenceMatcher(None, normalize(a), normalize(b), autojunk=False).ratio() >= 0.85


async def label_for(db, meeting, labels, voice):
    if voice in labels:
        return labels[voice]
    last = (await db.execute(text("""SELECT COALESCE(MAX(CAST(SUBSTRING(label,9) AS UNSIGNED)),0)
        FROM speaker_labels WHERE meeting_id=:m"""), {"m": meeting})).scalar_one()
    label = f"SPEAKER_{last + 1}"
    await db.execute(text("""INSERT INTO speaker_labels(id,meeting_id,label,created_at,updated_at)
        VALUES (:id,:m,:label,:at,:at)"""), dict(id=str(uuid4()), m=meeting, label=label, at=now()))
    labels[voice] = label
    return label


async def save_segments(sessions, stream, chunks, words, speaker_labels):
    labels = dict(speaker_labels)
    async with sessions.begin() as db:
        context = await locked_context(db, stream.meeting)
        if context["status"] == "ENDED":
            # Worker tiếp quản các khúc chưa chốt khi bắt đầu phiên âm bù.
            stage = await db.scalar(text("SELECT status FROM processing_jobs WHERE meeting_id=:m"),
                                    {"m": stream.meeting})
            if stage and stage != "PENDING":
                return
        await write_segments(db, stream, chunks, words, labels, "LIVE")
    speaker_labels.update(labels)


async def write_segments(db, stream, chunks, words, labels, source):
    for word in words:
        start, end = max(word.start, chunks[0].start), min(word.end, chunks[-1].end)
        if not word.text.strip() or end <= start:
            continue
        label = None if word.voice is None else await label_for(db, stream.meeting, labels, word.voice)
        args = dict(source=source, id=str(uuid4()), m=stream.meeting, stream=stream.id, kind="LABEL" if label else "USER",
                    user=None if label else stream.user, label=label, start=start, end=end,
                    value=word.text.strip(), confidence=round(word.confidence, 3), at=now(), duplicate=None)
        if stream.mode == "PER_DEVICE":
            rows = (await db.execute(text("""SELECT id,text,confidence FROM transcript_segments
                WHERE meeting_id=:m AND status='FINAL' AND speaker_kind='USER' AND speaker_user_id<>:user
                AND start_ms<:end AND end_ms>:start ORDER BY confidence DESC"""), args)).mappings()
            matched = next((row for row in rows if similar(row["text"], word.text)), None)
            if matched:
                if float(matched["confidence"]) >= args["confidence"]:
                    args["duplicate"] = matched["id"]
                else:
                    # Giữ segmentId đã hiển thị. Bản tin cập nhật thay cùng dòng trên SCR-11.
                    await db.execute(text("""INSERT INTO transcript_segments (id,meeting_id,stream_id,source,
                        start_ms,end_ms,speaker_kind,speaker_user_id,text,confidence,status,duplicate_of_id,
                        created_at,updated_at) SELECT :id,meeting_id,stream_id,source,start_ms,end_ms,
                        speaker_kind,speaker_user_id,text,confidence,'DUPLICATE',id,created_at,:at
                        FROM transcript_segments WHERE id=:old"""), {**args, "old": matched["id"]})
                    args["id"] = matched["id"]
                    await db.execute(text("""DELETE FROM outbox_events WHERE aggregate_id=:m
                        AND status='PENDING' AND event_type=:topic
                        AND JSON_UNQUOTE(JSON_EXTRACT(payload,'$.segmentId'))=:id"""),
                        {**args, "topic": topics.TRANSCRIPT_SEGMENT_FINALIZED})
        await db.execute(text("""INSERT INTO transcript_segments (id,meeting_id,stream_id,source,start_ms,end_ms,
            speaker_kind,speaker_user_id,speaker_label,text,confidence,status,duplicate_of_id,created_at,updated_at)
            VALUES (:id,:m,:stream,:source,:start,:end,:kind,:user,:label,:value,:confidence,
            IF(:duplicate IS NULL,'FINAL','DUPLICATE'),:duplicate,:at,:at)
            ON DUPLICATE KEY UPDATE source=:source,stream_id=:stream,start_ms=:start,end_ms=:end,speaker_user_id=:user,
            text=:value,confidence=:confidence,updated_at=:at,version=version+1"""), args)
        if args["duplicate"] is None and source == "LIVE":
            await outbox.append(db, topics.TRANSCRIPT_SEGMENT_FINALIZED, UUID(stream.meeting),
                datetime.now(timezone.utc), dict(meetingId=UUID(stream.meeting), segmentId=args["id"],
                startMs=start, endMs=end, speakerKey=f"label:{label}" if label else f"user:{stream.user}",
                speakerName=f"Người nói {label[8:]}" if label else stream.name, text=args["value"],
                confidence=args["confidence"]))
    await db.execute(text("UPDATE audio_chunks SET transcribed=TRUE WHERE id IN :ids")
                     .bindparams(bindparam("ids", expanding=True)), {"ids": [c.id for c in chunks]})
