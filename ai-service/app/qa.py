"""UC-SUM-07. Tìm đoạn và đối chiếu nguồn trong phạm vi một lần hỏi."""
import asyncio
import json
import re
import unicodedata
from datetime import timezone
from zoneinfo import ZoneInfo

from sqlalchemy import bindparam, text

from app.summary.prompts import clean, stamp
from app.summary.provider import Failure, provider_for

NOT_FOUND = "Không tìm thấy nội dung này trong cuộc họp"
STOP = set("ai cái có các cho của đã đang gì hay khi không là một nào những ở ra rằng rồi sao thì thế trong và vào với về được".split())


def keywords(question):
    words = re.findall(r"[^\W_]+", unicodedata.normalize("NFC", question).lower())
    return list(dict.fromkeys(word for word in words if len(word) > 1 and word not in STOP))


async def excerpts(db, meeting_id, question, limit):
    words = keywords(question)
    if not words:
        return []
    # ngram có thể chỉ khớp vài cặp ký tự rời. Cần ít nhất một từ trọn vẹn.
    hits = (await db.execute(text("""
        WITH hits AS (
            SELECT id, MATCH(text) AGAINST (:terms IN NATURAL LANGUAGE MODE) AS score
            FROM transcript_segments
            WHERE meeting_id=:m AND status='FINAL'
              AND MATCH(text) AGAINST (:terms IN NATURAL LANGUAGE MODE)
              AND REGEXP_LIKE(text COLLATE utf8mb4_0900_ai_ci, :pattern)
            ORDER BY score DESC, start_ms, id LIMIT :cap
        ), timeline AS (
            SELECT id, LAG(id) OVER w AS before_id, LEAD(id) OVER w AS after_id
            FROM transcript_segments WHERE meeting_id=:m AND status='FINAL'
            WINDOW w AS (ORDER BY start_ms, id)
        )
        SELECT t.* FROM hits h JOIN timeline t ON t.id=h.id
        ORDER BY h.score DESC,h.id"""),
        dict(m=meeting_id, terms=" ".join(words), cap=limit,
             pattern=r"(^|[^[:alnum:]])(" + "|".join(words) + r")([^[:alnum:]]|$)"))).all()
    if not hits:
        return []
    ids = list(dict.fromkeys(i for h in hits for i in (h.id, h.before_id, h.after_id) if i))[:limit]
    rows = (await db.execute(text("""
        SELECT s.id,s.start_ms,s.text,s.speaker_label,
               COALESCE(s.speaker_user_id,l.assigned_user_id) AS user_id,
               COALESCE(s.speaker_guest_name,l.guest_name,a.display_name) AS name
        FROM transcript_segments s
        LEFT JOIN speaker_labels l ON l.meeting_id=s.meeting_id AND l.label=s.speaker_label
        LEFT JOIN audio_streams a ON a.id=s.stream_id AND a.meeting_id=s.meeting_id AND a.user_id=s.speaker_user_id
        WHERE s.meeting_id=:m AND s.status='FINAL' AND s.id IN :ids
        """).bindparams(bindparam("ids", expanding=True)), dict(m=meeting_id, ids=ids))).all()
    by_id = {r.id: r for r in rows}
    return [by_id[i] for i in ids if i in by_id]


def safe_text(value):
    # Dữ liệu người dùng không thể đóng thẻ phân cách trong prompt.
    return clean(value).replace("<", "&lt;").replace(">", "&gt;")


def render(template, context, question, rows):
    people = json.loads(context.participants or "[]")
    names = {p["userId"]: p["displayName"] for p in people}
    date = context.started_at.replace(tzinfo=timezone.utc).astimezone(ZoneInfo(context.timezone))
    day = "Chủ nhật" if date.weekday() == 6 else f"Thứ {date.weekday() + 2}"
    lines, sources = [], {}
    for row in sorted(rows, key=lambda r: (r.start_ms, r.id)):
        value = re.sub(r"(^|(?<=[.,!?;:]))\s*(?:(?:ờ|à|ừm|ơ)\b[\s.,!?;:]*)+",
                       " ", safe_text(row.text), flags=re.I).strip()
        if not value:
            continue
        name = names.get(row.user_id) or row.name
        if not name:
            name = "Người nói " + row.speaker_label.removeprefix("SPEAKER_") if row.speaker_label else "Người tham gia"
        code = f"S{len(lines)+1:03}"
        lines.append(f"[{code}] [{stamp(row.start_ms)}] {safe_text(name)}: {value}")
        sources[code] = dict(segmentId=row.id, startMs=row.start_ms, speakerName=name)
    fields = dict(meetingTitle=safe_text(context.title), meetingDate=f"{day}, {date:%d/%m/%Y}",
                  question=safe_text(question), excerpts="\n".join(lines))
    return re.sub(r"\{\{(\w+)\}\}", lambda m: fields[m[1]], template), sources


async def generate(provider, system, prompt, schema):
    # Chừa thời gian cho Gateway (120 giây), thử lại lỗi tạm thời tối đa 3 lượt.
    try:
        async with asyncio.timeout(110):
            for attempt in range(3):
                try:
                    return await provider.generate(system, prompt, schema)
                except Failure as exc:
                    if not exc.transient or attempt == 2:
                        raise
                    await asyncio.sleep(2 ** attempt)
    except TimeoutError:
        raise Failure("LLM_UNAVAILABLE") from None


async def answer(settings, context, question, rows, config, template):
    if not rows:
        return NOT_FOUND, []
    if not template:
        raise Failure("LLM_UNAVAILABLE")
    prompts = json.loads(template.content)
    schema = json.loads(template.output_schema)
    provider = provider_for(context.llm_mode, settings, config)
    # Khi vượt cửa sổ ngữ cảnh, bỏ dần đoạn ưu tiên thấp, đánh lại mã theo thời gian.
    for size in range(len(rows), 0, -1):
        prompt, sources = render(prompts["user"], context, question, rows[:size])
        if not sources:
            return NOT_FOUND, []
        if provider.fits(prompts["system"], prompt, schema):
            break
    else:
        raise Failure("LLM_UNAVAILABLE")
    output = await generate(provider, prompts["system"], prompt, schema)
    valid = [sources[key] for key in dict.fromkeys(output["sources"]) if key in sources]
    if not output["found"] or not valid or not output["answer"].strip():
        return NOT_FOUND, []
    return output["answer"].strip(), valid
