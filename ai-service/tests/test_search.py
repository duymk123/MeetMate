"""NAM-07. Dữ liệu tổng hợp trong MySQL kiểm thử riêng."""
import asyncio
import os
from datetime import timedelta
from types import SimpleNamespace
from unittest.mock import AsyncMock
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors
from app.api import search
from app.live.meeting import MeetingClient
from app.live.store import now
from app.security import Actor, current_actor


def test_highlights_keep_original_unicode_positions():
    assert search.highlights("😀 Đầu, ĐẦU", "dau") == [{"start": 2, "end": 7}, {"start": 9, "end": 12}]
    assert search.highlights("Báo cáo BÁO CÁO", "bao cao") == [{"start": 0, "end": 7}, {"start": 8, "end": 15}]


def test_search_contract_and_fail_closed():
    app = FastAPI()
    errors.install(app)
    app.include_router(search.router)
    actor = Actor(uuid4(), "USER", None)
    team, meeting = uuid4(), uuid4()
    app.dependency_overrides[current_actor] = lambda: actor
    service = SimpleNamespace(viewable=AsyncMock(return_value=[]), participant=AsyncMock(return_value={"status": "REMOVED"}))
    app.state.meetings = service
    client = TestClient(app)
    url = "/api/v1/transcripts/search"
    params = dict(teamId=str(team), q="đề")
    for invalid in ({"q": "x"}, {"q": "  "}, {"q": "a"*101}, {"size": 51}, {"page": -1}):
        result = client.get(url, params={**params, **invalid})
        assert result.status_code == 400 and result.json()["code"] == "VALIDATION_ERROR"
    result = client.get(url, params={**params, "userId": str(uuid4())})
    assert result.json()["page"]["totalPages"] == 0
    service.viewable.assert_awaited_once_with(team, actor.user_id)
    service.viewable.side_effect = httpx.ConnectError("offline")
    result = client.get(url, params=params)
    assert result.status_code == 503 and result.json()["code"] == "MEETING_SERVICE_UNAVAILABLE"
    result = client.get(f"/api/v1/transcripts/{meeting}/search", params={"q": "bao cao"})
    assert result.status_code == 404


def test_viewable_service_contract():
    async def run():
        team, user, mid = uuid4(), uuid4(), uuid4()

        def answer(request):
            assert request.url.path == "/internal/meetings/viewable"
            assert dict(request.url.params) == {"teamId": str(team), "userId": str(user)}
            assert request.headers["Authorization"] == "Bearer service-test"
            return httpx.Response(200, json={"meetingIds": [str(mid)]})

        client = MeetingClient(SimpleNamespace(meeting_service_url="http://meeting.test"))
        await client.http.aclose()
        client.tokens.get_token = AsyncMock(return_value="service-test")
        async with httpx.AsyncClient(transport=httpx.MockTransport(answer), base_url="http://meeting.test") as http:
            client.http = http
            assert await client.viewable(team, user) == [str(mid)]
    asyncio.run(run())


@pytest.mark.skipif(not os.getenv("NAM07_TEST_DB_URL"), reason="Cần MySQL test đã migrate")
def test_mysql_search():
    asyncio.run(exercise())


async def exercise():
    engine = create_async_engine(os.environ["NAM07_TEST_DB_URL"])
    sessions = async_sessionmaker(engine)
    actor, team = Actor(uuid4(), "USER", None), uuid4()
    first, second, expired, forbidden, other, live = ids = [uuid4() for _ in range(6)]
    service = SimpleNamespace(viewable=AsyncMock(return_value=[str(x) for x in ids if x != forbidden]),
                              participant=AsyncMock(return_value={"status": "LEFT"}))
    request = SimpleNamespace(app=SimpleNamespace(state=SimpleNamespace(sessions=sessions, meetings=service)))
    try:
        async with sessions.begin() as db:
            for i, mid in enumerate(ids):
                at = now() - timedelta(days=i+1)
                await db.execute(text("""INSERT INTO meeting_contexts
                    (meeting_id,meeting_version,team_id,host_id,title,timezone,capture_mode,llm_mode,status,
                     started_at,ended_at,created_at,updated_at,transcript_expires_at)
                    VALUES (:m,1,:t,:u,'Test','UTC','ROOM','EXTERNAL_API',:status,:at,:at,:at,:at,:expires)"""),
                    dict(m=str(mid), t=str(uuid4() if mid == other else team), u=str(actor.user_id), at=at,
                         status="LIVE" if mid == live else "ENDED", expires=at if mid == expired else None))
                values = ["Báo cáo đầu kỳ"] * (7 if mid == first else 1)
                if mid == first:
                    values += ["😀 BÁO CÁO", "%_ +-", "ĐĐ", "Chỉ có báo"] + ["Kết quả"] * 501
                await db.execute(text("""INSERT INTO transcript_segments
                    (id,meeting_id,source,start_ms,end_ms,speaker_kind,speaker_guest_name,text,confidence,
                     created_at,updated_at,status,duplicate_of_id)
                    VALUES (:id,:m,'LIVE',:start,:end,'GUEST','Nam',:value,0.9,:at,:at,:status,:dup)"""),
                    [dict(id=str(uuid4()), m=str(mid), start=j*100, end=j*100+90, value=value, at=at,
                          status="DUPLICATE" if j == len(values) else "FINAL",
                          dup=str(uuid4()) if j == len(values) else None)
                     for j, value in enumerate(values + ["Báo cáo"])])
        page = await search.search_team(team, "bao cao", request, actor, 0, 1)
        assert page["page"] == dict(size=1, number=0, totalElements=2, totalPages=2)
        group = page["content"][0]
        assert group["meetingId"] == str(first) and group["total"] == 8 and len(group["matches"]) == 5
        assert (await search.search_team(team, "BÁO CÁO", request, actor, 1, 1))["content"][0]["meetingId"] == str(second)
        capped = await search.search_meeting(first, "ket qua", request, actor)
        assert capped["total"] == 501 and len(capped["matches"]) == 500
        assert [hit["startMs"] for hit in capped["matches"]] == list(range(1100, 51100, 100))
        for q, expected in [("bao cao", 8), ("dau", 7), ("dd", 1), ("%_", 1), ("+-", 1), ("trống", 0)]:
            result = await search.search_meeting(first, q, request, actor)
            assert result["total"] == expected, q
        with pytest.raises(errors.BusinessError) as error:
            await search.search_meeting(expired, "bao", request, actor)
        assert error.value.status == 410
    finally:
        async with sessions.begin() as db:
            await db.execute(text("DELETE FROM meeting_contexts WHERE meeting_id=:id"), [{"id": str(mid)} for mid in ids])
        await engine.dispose()
