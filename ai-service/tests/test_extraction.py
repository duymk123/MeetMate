"""UC-TASK-01 dùng ví dụ sprint-3, không gửi nội dung tới nhà cung cấp."""
import asyncio
import json
from datetime import date, time
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock
from zoneinfo import ZoneInfo

import httpx
import pytest
from jsonschema import Draft7Validator

from app.clients.tasks import ExistingTask, TaskClient
from app.config import Settings
from app.live.store import utc
from app.summary.extraction import deduplicate, due_at, extract, original_quote, resolve_assignee
from app.summary.provider import Failure

DOCS = Path(__file__).resolve().parents[2] / "docs"
SAMPLE = DOCS / "ai/examples/sprint-3"


def read(path):
    return json.loads(path.read_text(encoding="utf8"))


def inputs():
    context = read(SAMPLE / "context.json")
    job = dict(title=context["variables"]["meetingTitle"], timezone=context["variables"]["timezone"],
               started_at=utc(context["startedAt"]), host_id=context["participants"][0]["userId"],
               participants=json.dumps(context["participants"]), bookmarks="[]", agenda="[]")
    rows = [SimpleNamespace(id=s["segmentId"], text=s["text"], speaker_kind="USER",
                            speaker_user_id=s["speakerUserId"],
                            start_ms=s["startMs"], end_ms=s["startMs"] + 1000) for s in context["segments"]]
    files = DOCS / "ai/prompts"
    prompts = {k: (files / f"extraction-v1.{k}.txt").read_text(encoding="utf8") for k in ("user", "system")}
    template = dict(content=json.dumps(prompts),
                    output_schema=(DOCS / "ai/schemas/extraction-output.schema.json").read_text(encoding="utf8"))
    return job, rows, template


class Model:
    overlap = 2

    def __init__(self, items, limit=100):
        self.items = items
        self.limit = limit
        self.prompts = []

    def fits(self, system, user, schema):
        return user.count("[S0") <= self.limit

    async def generate(self, system, user, schema):
        self.prompts.append(user)
        result = {"items": self.items}
        Draft7Validator(schema).validate(result)
        return result


def test_sample_and_calendar():
    job, rows, template = inputs()
    context = read(SAMPLE / "context.json")
    model = Model(read(SAMPLE / "expected-extraction.json")["items"])
    items = asyncio.run(extract(model, template, job, rows, [], time(17)))["items"]
    assert context["variables"]["calendar"] in model.prompts[0]
    assert context["variables"]["meetingDate"] in model.prompts[0]
    assert job["host_id"] not in model.prompts[0] and rows[0].id not in model.prompts[0]
    assert len(items) == 4
    assert set(items[0]) == set(read(DOCS / "kafka/samples/actionitems.extracted.json")["items"][0])
    assert [i["itemKey"] for i in items] == ["item-1", "item-2", "item-3", "item-4"]
    assert [i["startMs"] for i in items] == [100000, 112000, 144000, 151000]
    assert items[0]["suggestedAssigneeId"] == context["participants"][1]["userId"]
    assert items[0]["speakerName"] == "Lan"
    assert items[0]["segmentIds"] == [rows[13].id, rows[14].id]
    assert items[0]["dueAt"] == "2026-12-17T10:00:00Z"
    assert items[2]["suggestedAssigneeId"] is None
    assert items[3]["dueAt"] is None and "trong tuần này" in items[3]["description"]


def test_split_overlap_invalid_evidence_and_reextraction():
    job, rows, template = inputs()
    a, b, c, d = read(SAMPLE / "expected-extraction.json")["items"]
    model = Model([a, a | dict(title="Trùng", confidence=0.4, evidence=["S014", "S016"]),
                   b, c | dict(quote="Câu không tồn tại"), d | dict(evidence=["S404"])], limit=8)
    existing = [ExistingTask(status="REJECTED", title="  " + b["title"].upper() + "  ")]
    items = asyncio.run(extract(model, template, job, rows, existing, time(17)))["items"]
    assert len(model.prompts) > 1
    assert all("[REJECTED]" in p for p in model.prompts)
    assert len(items) == 1 and items[0]["title"] == a["title"]
    assert items[0]["segmentIds"] == [r.id for r in rows[13:16]]


def test_only_part_sources_are_allowed():
    job, rows, template = inputs()
    a = read(SAMPLE / "expected-extraction.json")["items"][0]

    class FirstOnly(Model):
        async def generate(self, system, user, schema):
            if self.prompts:
                self.items = []
            return await super().generate(system, user, schema)

    assert asyncio.run(extract(FirstOnly([a], 6), template, job, rows, [], time(17))) == {"items": []}


def test_quote_is_literal_slice_and_name_must_match():
    assert original_quote("Lan nói: Ha\u0300  viết\nbài.", "“HÀ viết bài!”") == "Ha\u0300  viết\nbài"
    assert original_quote("Lan đã nói", "lan nói") is None
    assert original_quote("Lan nói", "...") is None
    users = {"P1": "a", "P2": "b", "P3": "c"}
    names = {"a": "Lan", "b": "Hà", "c": "Hà"}
    assert resolve_assignee(dict(assignee="P2", assigneeName=" LAN "), users, names) == "a"
    assert resolve_assignee(dict(assignee="P1", assigneeName="Hà"), users, names) is None
    assert resolve_assignee(dict(assignee="P2", assigneeName=None), users, names) == "b"


@pytest.mark.parametrize("day,clock,expected", [
    ("2026-12-18", "09:00", "2026-12-18T02:00:00Z"),
    ("2026-12-15", None, "2026-12-15T11:30:00Z"),
    ("2027-12-15", "01:00", "2027-12-14T18:00:00Z"),
    ("2026-12-14", None, None), ("2027-12-16", None, None), ("2027-02-30", None, None),
])
def test_deadline(day, clock, expected):
    assert due_at(dict(dueDate=day, dueTime=clock), date(2026, 12, 15),
                  ZoneInfo("Asia/Ho_Chi_Minh"), time(18, 30)) == expected


def test_limit_after_merging_and_chronological_order():
    order = {str(i): i for i in range(35)}
    items = [dict(title=f"Việc {i}", confidence=i / 40, segmentIds=[str(i)], suggestedAssigneeId=None)
             for i in range(35)]
    items.append(items[-1] | dict(title="VIỆC 34!", segmentIds=["0"], confidence=0.99))
    result = deduplicate(items, order, [])
    assert len(result) == 30
    assert result[0]["segmentIds"] == ["0", "34"] and result[1]["title"] == "Việc 5"


def test_client_refreshes_once_and_does_not_treat_error_as_empty():
    async def check():
        tokens = SimpleNamespace(get_token=AsyncMock(side_effect=["a", "b", "c"]), invalidate=lambda: None)
        replies = iter([401, 200, 503])

        def handle(req):
            assert req.url.path == "/internal/tasks" and req.url.params["meetingId"] == "m"
            status = next(replies)
            if status == 200:
                assert req.headers["Authorization"] == "Bearer b"
            return httpx.Response(status, json=[{"title": "Việc cũ", "status": "CANCELLED"}])

        client = TaskClient(Settings(_env_file=None), tokens)
        await client.http.aclose()
        async with httpx.AsyncClient(base_url="http://task.test", transport=httpx.MockTransport(handle)) as http:
            client.http = http
            assert (await client.existing("m"))[0].status == "CANCELLED"
            with pytest.raises(Failure, match="EXTRACTION_FAILED") as exc:
                await client.existing("m")
            assert exc.value.transient

    asyncio.run(check())
