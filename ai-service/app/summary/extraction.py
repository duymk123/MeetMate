"""UC-TASK-01: trích xuất theo phần, kiểm lời gốc và dựng items cho task-service."""
import json
import math
import re
import unicodedata
from calendar import monthrange
from datetime import date, datetime, time, timedelta, timezone
from zoneinfo import ZoneInfo

from app.summary.prompts import clean, prepare, speaker_name, split_parts

WEEKDAYS = ("Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ Nhật")


def java_length(value):
    """@Size của consumer đếm theo đơn vị UTF-16, kể cả khi có emoji."""
    return len((value or "").encode("utf-16-le")) // 2


def truncate(value, limit):
    if not value or len(value) * 2 <= limit:
        return value
    return value.encode("utf-16-le")[:2 * limit].decode("utf-16-le", errors="ignore")


def normalize(value):
    return " ".join(unicodedata.normalize("NFC", value or "").casefold().split())


def title_key(value):
    return " ".join(re.findall(r"\w+", normalize(value)))


def original_quote(text, quote):
    """Tìm trên chuỗi chuẩn hóa nhưng giữ nguyên dấu, chữ hoa và khoảng trắng của nguồn."""
    needle = normalize(quote)
    left, right = 0, len(needle)
    while left < right and (needle[left].isspace() or unicodedata.category(needle[left])[0] == "P"):
        left += 1
    while right > left and (needle[right-1].isspace() or unicodedata.category(needle[right-1])[0] == "P"):
        right -= 1
    needle = needle[left:right]
    if not needle:
        return None
    normalized, offsets = [], []
    i = 0
    while i < len(text):
        start = i
        i += 1
        if text[start].isspace():
            while i < len(text) and text[i].isspace():
                i += 1
            part = " "
        else:
            while i < len(text) and unicodedata.combining(text[i]):
                i += 1
            part = normalize(text[start:i])
        normalized.append(part)
        offsets.extend([(start, i)] * len(part))
    pos = "".join(normalized).find(needle)
    if pos < 0:
        return None
    value = text[offsets[pos][0]:offsets[pos + len(needle) - 1][1]]
    if normalize(value) == needle and java_length(value) <= 2000:
        return value
    return None


def resolve_assignee(item, users, names):
    uid = users.get(item["assignee"])
    mentioned = normalize(item["assigneeName"])
    if uid and (not mentioned or normalize(names[uid]) == mentioned):
        return uid
    matches = [key for key, value in names.items() if mentioned and normalize(value) == mentioned]
    return matches[0] if len(matches) == 1 else None


def due_at(item, day, zone, default_time):
    if not item["dueDate"]:
        return None
    try:
        due = date.fromisoformat(item["dueDate"])
        last = day.replace(year=day.year + 1, day=min(day.day, monthrange(day.year + 1, day.month)[1]))
        if not day <= due <= last:
            return None
        clock = time.fromisoformat(item["dueTime"]) if item["dueTime"] else default_time
        local = datetime.combine(due, clock, tzinfo=zone)
        utc = local.astimezone(timezone.utc)
        if utc.astimezone(zone) != local:  # Giờ địa phương không tồn tại khi chuyển giờ mùa hè.
            return None
        return utc.isoformat(timespec="seconds").replace("+00:00", "Z")
    except (ValueError, OverflowError):
        return None


def checked_item(item, evidence, users, names, day, zone, default_time):
    if not title_key(item["title"]) or not math.isfinite(item["confidence"]):
        return None
    if java_length(item["title"]) > 200 or java_length(item["dueText"]) > 200:
        return None
    for row in evidence:
        quote = original_quote(row.text, item["quote"])
        if quote:
            break
    else:
        return None
    uid = resolve_assignee(item, users, names)
    due = due_at(item, day, zone, default_time)
    description = item["description"]
    if not due and item["dueText"] and normalize(item["dueText"]) not in normalize(description):
        extra = "Hạn theo lời họp: " + item["dueText"]
        prefix = truncate(description or "", 1999 - java_length(extra))
        description = (prefix + "\n" + extra).strip()
    description = truncate(description, 2000)
    return dict(title=item["title"], description=description, priority=item["priority"],
                suggestedAssigneeId=uid, suggestedAssigneeName=item["assigneeName"] or names.get(uid),
                dueAt=due, originalDueText=item["dueText"], confidence=item["confidence"],
                segmentIds=[r.id for r in evidence], quote=quote, startMs=row.start_ms,
                speakerName=speaker_name(row, names))


def deduplicate(items, order, existing):
    """Gộp cả liên kết bắc cầu giữa các phần. Mỗi nhóm lấy nội dung của mục tin cậy nhất."""
    # Mỗi khóa trỏ đến nhóm chứa nó. Khóa tên và khóa người + đoạn độc lập với nhau.
    groups = {}
    owners = {}
    for i, item in enumerate(items):
        keys = {title_key(item["title"])}
        if item["suggestedAssigneeId"]:
            keys.update((item["suggestedAssigneeId"], sid) for sid in item["segmentIds"])
        matches = {owners[k] for k in keys if k in owners}
        best = item
        segments = set(item["segmentIds"])
        for old in sorted(matches):
            value, refs, old_keys = groups.pop(old)
            if value["confidence"] >= best["confidence"]:
                best = value
            keys.update(old_keys)
            segments.update(refs)
        groups[i] = best, segments, keys
        for k in keys:
            owners[k] = i

    excluded = {title_key(t.title) for t in existing}
    kept = []
    for value, refs, keys in groups.values():
        if keys.isdisjoint(excluded):
            kept.append(value | dict(segmentIds=sorted(refs, key=order.__getitem__)))
    kept = sorted(kept, key=lambda x: -x["confidence"])[:30]
    kept.sort(key=lambda x: order[x["segmentIds"][0]])
    return [item | dict(itemKey=f"item-{i}") for i, item in enumerate(kept, 1)]


async def extract(provider, template, job, rows, existing, default_time):
    fields, lines, ids, users = prepare(job, rows)
    names = {p["userId"]: clean(p["displayName"]) for p in json.loads(job["participants"])}
    zone = ZoneInfo(job["timezone"])
    day = job["started_at"].replace(tzinfo=timezone.utc).astimezone(zone).date()
    dates = [day + timedelta(days=i) for i in range(21)]
    fields.update(
        timezone=job["timezone"], meetingDate=f"{WEEKDAYS[day.weekday()]}, {day:%d/%m/%Y}",
        calendar="\n".join(f"{d}: {WEEKDAYS[d.weekday()]}" for d in dates),
        agenda="\n".join(f"{i}. {clean(v)}" for i, v in enumerate(json.loads(job["agenda"]), 1)) or "(không có)",
        existingTasks="\n".join(f"- [{t.status}] {clean(t.title)}" for t in existing) or "(không có)",
    )
    prompts, schema = json.loads(template["content"]), json.loads(template["output_schema"])
    system = prompts["system"]

    def render(part):
        values = fields | {"transcript": "\n".join(line[2] for line in part)}
        return re.sub(r"\{\{(\w+)\}\}", lambda match: values[match[1]], prompts["user"])

    if provider.fits(system, render(lines), schema):
        parts = [lines]
    else:
        parts = split_parts(lines, provider.overlap, lambda part: provider.fits(system, render(part), schema))
    by_id = {r.id: r for r in rows}
    order = {sid: index for index, sid in enumerate(ids.values())}
    items = []
    for part in parts:
        result = await provider.generate(system, render(part), schema)
        allowed = {line[2].split("]")[0][1:] for line in part}
        for item in result["items"]:
            refs = {ids[code] for code in item["evidence"] if code in allowed}
            evidence = [by_id[sid] for sid in sorted(refs, key=order.__getitem__)]
            checked = checked_item(item, evidence, users, names, day, zone, default_time)
            if checked:
                items.append(checked)
    return {"items": deduplicate(items, order, existing)}
