"""Dựng prompt, chia theo thời gian và đổi bằng chứng về id thật."""
import json
import re
from datetime import timezone
from zoneinfo import ZoneInfo

from app.summary.provider import Failure


def clean(value):
    return " ".join(re.sub(r"</?(?:phien_am|tom_tat_phan)\s*>", "", value or "", flags=re.I).split())


def stamp(ms):
    minutes, seconds = divmod(ms // 1000, 60)
    if minutes >= 60:
        return f"{minutes // 60}:{minutes % 60:02}:{seconds:02}"
    return f"{minutes:02}:{seconds:02}"


def speaker_name(row, names):
    # UC-TRANS-04 A2: người nói sửa riêng trên đoạn được ưu tiên hơn ánh xạ của nhãn gốc.
    if row.speaker_kind == "USER":
        name = names.get(row.speaker_user_id)
    elif row.speaker_kind == "GUEST":
        name = clean(row.speaker_guest_name)
    else:
        name = names.get(row.assigned_user_id) or clean(row.guest_name)
    return name or "Người nói " + (row.speaker_label or "SPEAKER_?")[8:]


def prepare(job, rows):
    people = sorted(json.loads(job["participants"]), key=lambda p: p["userId"] != job["host_id"])
    users = {f"P{i}": p["userId"] for i, p in enumerate(people, 1)}
    names = {p["userId"]: clean(p["displayName"]) for p in people}
    date = job["started_at"].replace(tzinfo=timezone.utc).astimezone(ZoneInfo(job["timezone"]))
    day = "Chủ nhật" if date.weekday() == 6 else f"Thứ {date.weekday() + 2}"
    fields = dict(meetingTitle=clean(job["title"]), meetingDate=f"{day}, {date:%d/%m/%Y %H:%M} ({job['timezone']})",
                  participants="\n".join(f"{k}: {names[u]}" + (" (chủ trì)" if u == job["host_id"] else "")
                                         for k, u in users.items()),
                  agenda="\n".join(map(clean, json.loads(job["agenda"]))),
                  bookmarks="\n".join(f"[{stamp(b['offsetMs'])}] {clean(b.get('note'))}"
                                      for b in json.loads(job["bookmarks"])))
    ids, lines, count = {}, [], 0
    for row in rows:
        value = re.sub(r"(^|(?<=[.,!?;:]))\s*(?:(?:ờ|à|ừm|ơ)\b[\s.,!?;:]*)+",
                       " ", clean(row.text), flags=re.I).strip()
        if not value:
            continue
        code = f"S{len(ids)+1:03}"
        ids[code] = row.id
        count += len(value.split())
        name = speaker_name(row, names)
        lines.append((row.start_ms, row.end_ms, f"[{code}] [{stamp(row.start_ms)}] {name}: {value}"))
    if count < 50:
        raise Failure("INSUFFICIENT_CONTENT")
    return fields, lines, ids, users


def verify(result, ids, users):
    dropped = invalid = 0

    def evidence(codes):
        nonlocal invalid
        invalid += sum(code not in ids for code in codes)
        return set(codes).intersection(ids)

    def ordered(codes):
        return [ids[k] for k in sorted(codes, key=lambda k: int(k[1:]))]

    def items(values, parent):
        nonlocal dropped
        kept = []
        for item in values:
            codes = evidence(item["evidence"])
            if codes:
                kept.append(dict(text=item["text"], evidence=ordered(codes)))
                parent.update(codes)
            else:
                dropped += 1
        return kept

    topics = []
    for topic in result["topics"]:
        codes = evidence(topic.get("evidence", []))
        points = items(topic["points"], codes)
        if points:
            topics.append(dict(title=topic["title"], points=points, evidence=ordered(codes)))
        else:
            dropped += 1
    issues = [dict(text=i["text"], mentionedUserIds=list(dict.fromkeys(
        users[k] for k in i.get("mentioned", []) if k in users))) for i in result["openIssues"]]
    content = dict(overview=result["overview"], topics=topics, decisions=items(result["decisions"], set()),
                   openIssues=issues)
    return content, dropped, invalid


def split_parts(lines, overlap, fits):
    """Chia tại ranh giới đoạn, bảo đảm mỗi phần thêm ít nhất một đoạn mới."""
    parts = []
    start = done = 0
    while done < len(lines):
        # Tìm phần lớn nhất vừa ngữ cảnh, ưu tiên khoảng lặng ở 20% cuối.
        lo, hi = start, len(lines)
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if fits(lines[start:mid]):
                lo = mid
            else:
                hi = mid - 1
        if lo <= done:
            if start < done:
                start = done
                continue
            raise Failure("LLM_UNAVAILABLE")
        if lo < len(lines):
            lo = max(range(max(done + 1, lo - (lo - start) // 5), lo + 1),
                     key=lambda i: (lines[i][0] - lines[i-1][1], i))
        parts.append(lines[start:lo])
        start, done = max(start + 1, lo - overlap), lo
    return parts


async def summarize(provider, template, fields, lines):
    prompts = json.loads(template["content"])
    system, schema = prompts["system"], json.loads(template["output_schema"])

    def render(name, **extra):
        values = fields | extra
        return re.sub(r"\{\{(\w+)\}\}", lambda m: str(values[m[1]]), prompts[name])

    def transcript(part):
        return "\n".join(line[2] for line in part)

    user = render("user", transcript=transcript(lines))
    if provider.fits(system, user, schema):
        return await provider.generate(system, user, schema)

    partial = prompts["partialSchema"]

    def chunk(part, index, count):
        return render("partial.user", transcript=transcript(part), partIndex=index, partCount=count,
                      partRange=stamp(part[0][0]) + "–" + stamp(part[-1][1]))

    parts = split_parts(lines, provider.overlap, lambda part:
                        provider.fits(system, chunk(part, len(lines), len(lines)), partial))

    # Mã tồn tại ở cuộc họp nhưng không thuộc phần đã gửi cũng không phải bằng chứng.
    def restrict(output, allowed):
        for item in evidenced(output):
            if "evidence" in item:
                item["evidence"] = [k for k in item["evidence"] if k in allowed]
        return output

    def evidenced(output):
        yield from output["decisions"]
        for topic in output["topics"]:
            yield topic
            yield from topic["points"]

    results = []
    for i, part in enumerate(parts, 1):
        value = await provider.generate(system, chunk(part, i, len(parts)), partial)
        results.append(restrict(value, {line[2].split("]")[0][1:] for line in part}))

    def merge(group):
        data = json.dumps(group, ensure_ascii=False, separators=(",", ":")).replace("<", "\\u003c")
        return render("merge.user", partSummaries=data)

    async def combine(group):
        allowed = {k for value in group for item in evidenced(value) for k in item.get("evidence", [])}
        return restrict(await provider.generate(system, merge(group), schema), allowed)

    while not provider.fits(system, merge(results), schema):
        if any("partSummary" in v for v in results):
            for v in results:
                v.pop("partSummary", None)
            continue
        merged = []
        for i in range(0, len(results), 2):
            pair = results[i:i+2]
            if len(pair) == 1:
                if len(results) == 1:
                    raise Failure("LLM_UNAVAILABLE")
                merged.append(pair[0])
            else:
                merged.append(await combine(pair))
        results = merged
    return await combine(results)
