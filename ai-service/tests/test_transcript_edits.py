"""NAM-13. Kiểm cả quyền, lịch sử và dữ liệu đọc lại sau khi chỉnh phiên âm."""
import asyncio
import json
import os
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import UUID, uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors
from app.api import search, transcripts
from app.security import Actor, current_actor

DB = os.getenv("NAM13_TEST_DB_URL")


def fixture():
    mid, host, member, sid = (str(uuid4()) for _ in range(4))
    detail = dict(meetingId=mid, hostId=host, status="ENDED", participants=[
        dict(userId=host, displayName="Nam", role="HOST", status="LEFT"),
        dict(userId=member, displayName="Hà", role="PARTICIPANT", status="LEFT")])
    app = FastAPI()
    errors.install(app)
    app.include_router(transcripts.router)
    app.include_router(search.router)
    app.state.meetings = SimpleNamespace(detail=AsyncMock(return_value=detail),
                                         participant=AsyncMock(return_value={"status": "LEFT"}),
                                         viewable=AsyncMock(return_value=[mid]))
    app.dependency_overrides[current_actor] = lambda: Actor(UUID(host), "USER", None)
    base = f"/api/v1/transcripts/{mid}"
    return SimpleNamespace(app=app, detail=detail, mid=mid, host=host, member=member, sid=sid, base=base,
                           segment=f"{base}/segments/{sid}", label=f"{base}/speakers/SPEAKER_1")


@pytest.mark.parametrize("method,body", [
    ("PATCH", {"text": " "}), ("PATCH", {"text": "a" * 5001}), ("PATCH", {}),
    ("PATCH", {"speakerUserId": str(uuid4()), "speakerGuestName": "An"}),
    ("PATCH", {"text": "ok", "version": False}), ("PUT", {"guestName": " A "}),
    ("PUT", {"guestName": "a" * 51}), ("PUT", {"userId": str(uuid4()), "guestName": "An"}), ("PUT", {}),
])
def test_validation(method, body):
    f = fixture()
    response = TestClient(f.app).request(method, f.segment if method == "PATCH" else f.label,
                                         json={"version": 0} | body)
    assert response.status_code == 400 and response.json()["code"] == "VALIDATION_ERROR"
    f.app.state.meetings.detail.assert_not_called()


@pytest.mark.parametrize("method", ["PATCH", "PUT"])
def test_write_access(method):
    f = fixture()
    http = TestClient(f.app)

    def submit():
        return (http.patch(f.segment, json=dict(version=0, speakerUserId=f.member)) if method == "PATCH"
                else http.put(f.label, json=dict(version=0, userId=f.member)))

    f.detail["participants"][1]["status"] = "REMOVED"
    assert submit().json()["code"] == "NOT_A_PARTICIPANT"
    f.detail["participants"].pop()
    assert submit().status_code == 400
    f.detail["status"] = "LIVE"
    assert submit().json()["code"] == "INVALID_STATE"
    f.detail["status"] = "ENDED"
    f.app.dependency_overrides[current_actor] = lambda: Actor(UUID(f.member), "ADMIN", None)
    assert submit().status_code == 403
    f.app.dependency_overrides.clear()
    assert submit().status_code == 401


@pytest.mark.skipif(not DB, reason="Cần NAM13_TEST_DB_URL trỏ tới MySQL riêng đã migrate")
def test_mysql_edits():
    asyncio.run(exercise())


async def exercise():
    f = fixture()
    engine = create_async_engine(DB, hide_parameters=True)
    f.app.state.sessions = sessions = async_sessionmaker(engine)
    args = dict(m=f.mid, u=f.host, sid=f.sid)
    try:
        async with sessions.begin() as db:
            await db.execute(text("""INSERT INTO meeting_contexts (meeting_id,meeting_version,team_id,host_id,
                title,timezone,capture_mode,llm_mode,status,started_at,ended_at,created_at,updated_at)
                VALUES (:m,1,:u,:u,'Test','UTC','ROOM','INTERNAL','ENDED',NOW(),NOW(),NOW(),NOW())"""), args)
            await db.execute(text("""INSERT INTO speaker_labels (id,meeting_id,label,created_at,updated_at)
                VALUES (UUID(),:m,'SPEAKER_1',NOW(),NOW())"""), args)
            await db.execute(text("""INSERT INTO transcript_segments (id,meeting_id,source,start_ms,end_ms,
                speaker_kind,speaker_label,text,confidence,created_at,updated_at)
                VALUES (:id,:m,'BACKFILL',:at,:at+10,'LABEL','SPEAKER_1','Nội dung cũ',1,NOW(),NOW())"""),
                [dict(m=f.mid, id=f.sid if i == 0 else str(uuid4()), at=i*100) for i in range(5)])

        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=f.app), base_url="http://test") as http:
            body = dict(version=0, userId=f.member)
            replies = await asyncio.gather(http.put(f.label, json=body), http.put(f.label, json=body))
            ok, stale = sorted(replies, key=lambda r: r.status_code)
            assert ok.status_code == 200 and ok.json()["segmentCount"] == 5
            assert [s["speaker"]["displayName"] for s in ok.json()["samples"]] == ["Hà"] * 3
            assert stale.status_code == 409 and stale.json()["code"] == "CONCURRENT_UPDATE"
            assert (await http.patch(f.segment, json=dict(version=0, text="Cũ"))).status_code == 409
            assert (await http.patch(f.base + "/segments/" + str(uuid4()), json=dict(version=0, text="X"))).status_code == 404
            assert (await http.put(f.label + "2", json=body)).status_code == 404
            changes = await asyncio.gather(*(http.patch(f.segment, json=dict(version=1, text="Nội dung mới"))
                                            for _ in range(2)))
            updated, stale = sorted(changes, key=lambda r: r.status_code)
            assert stale.status_code == 409 and updated.json()["edited"]
            assert updated.json()["speaker"]["displayName"] == "Hà"
            individual = await http.patch(f.segment, json=dict(version=2, speakerGuestName="An"))
            assert individual.json()["speaker"]["speakerKey"] == "guest:An"
            label = (await http.put(f.label, json=dict(version=1, guestName="Khách mời"))).json()
            assert label["assignedUserId"] is None and label["segmentCount"] == 4
            assert (await http.get(f.base + "/speakers")).json() == [label]
            lines = (await http.get(f.base + "/segments")).json()["segments"]
            assert lines[0] == individual.json()
            assert [l["speaker"]["displayName"] for l in lines[1:]] == ["Khách mời"] * 4
            assert all(l["version"] == 2 and not l["edited"] for l in lines[1:])
            matches = (await http.get(f.base + "/search", params={"q": "nội dung"})).json()["matches"]
            assert [hit["speaker"] for hit in matches] == [l["speaker"] for l in lines]
            team = (await http.get("/api/v1/transcripts/search", params=dict(q="mới", teamId=f.host))).json()
            assert team["content"][0]["matches"][0]["speaker"]["displayName"] == "An"
            result = await http.patch(f.segment, json=dict(version=3, text="Đã sửa", speakerUserId=f.member))
            assert result.json()["speaker"]["displayName"] == "Hà"
            assert (await http.patch(f.segment, json=dict(version=4, text="Đã sửa"))).json()["version"] == 4

            async with sessions.begin() as db:
                edits = (await db.execute(text("""SELECT * FROM transcript_segment_edits WHERE segment_id=:sid
                    ORDER BY edited_at"""), args)).all()
                assert len(edits) == 3 and all(e.edited_by == f.host for e in edits)
                assert (edits[0].old_text, edits[0].new_text, edits[0].old_speaker) == ("Nội dung cũ", "Nội dung mới", None)
                assert edits[1].old_text is None and json.loads(edits[1].old_speaker)["label"] == "SPEAKER_1"
                assert json.loads(edits[1].new_speaker)["guestName"] == "An"
                assert json.loads(edits[2].new_speaker)["userId"] == f.member and edits[2].new_text == "Đã sửa"
                assert await db.scalar(text("SELECT COUNT(*) FROM outbox_events WHERE aggregate_id=:m"), args) == 0
                await db.execute(text("""UPDATE meeting_contexts SET transcript_expires_at=UTC_TIMESTAMP(6)
                    WHERE meeting_id=:m"""), args)
            assert (await http.patch(f.segment, json=dict(version=4, text="Sau hạn"))).status_code == 410
            assert (await http.put(f.label, json=dict(version=2, userId=f.host))).status_code == 410
    finally:
        await engine.dispose()
