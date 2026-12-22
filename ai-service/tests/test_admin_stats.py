"""NAM-18. Dùng bảng tạm theo schema đã migrate, không phụ thuộc dữ liệu của test khác."""
import asyncio
import os
from uuid import uuid4

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from sqlalchemy import text
from sqlalchemy.ext.asyncio import async_sessionmaker, create_async_engine

from app import errors
from app.api.admin_ai import router
from app.security import Actor, ServiceCaller, authenticate

PATH = "/api/v1/admin/ai/stats"
DB = os.getenv("NAM18_TEST_DB_URL")


def make_app():
    app = FastAPI()
    errors.install(app)
    app.include_router(router)
    return app


def test_admin_only_and_period():
    app = make_app()
    client = TestClient(app)
    assert client.get(PATH).status_code == 401
    for principal in (Actor(uuid4(), "USER", None), ServiceCaller("meetmate-team-service", "SVC_TEAM")):
        app.dependency_overrides[authenticate] = lambda: principal
        response = client.get(PATH)
        assert response.status_code == 403 and response.json()["code"] == "FORBIDDEN"
    app.dependency_overrides[authenticate] = lambda: Actor(uuid4(), "ADMIN", None)
    for value in ("", "1d", "30", "90D"):
        response = client.get(PATH, params={"period": value})
        assert response.status_code == 400 and response.json()["code"] == "VALIDATION_ERROR"


@pytest.mark.skipif(not DB, reason="Cần NAM18_TEST_DB_URL trỏ tới MySQL riêng đã migrate")
def test_stats_mysql():
    asyncio.run(exercise())


async def exercise():
    app = make_app()
    app.dependency_overrides[authenticate] = lambda: Actor(uuid4(), "ADMIN", None)
    engine = create_async_engine(DB, hide_parameters=True)
    try:
        async with engine.connect() as conn:
            await conn.begin()
            # Chỉ lấy các cột dùng trong truy vấn. Bảng tạm cùng tên chỉ tồn tại trên kết nối này.
            await conn.execute(text("""CREATE TEMPORARY TABLE transcript_segments AS
                SELECT id,meeting_id,start_ms,end_ms,status,created_at FROM transcript_segments WHERE FALSE"""))
            await conn.execute(text("""CREATE TEMPORARY TABLE processing_jobs AS
                SELECT status,llm_mode,failure_reason,completed_at FROM processing_jobs WHERE FALSE"""))
            app.state.sessions = async_sessionmaker(conn, join_transaction_mode="create_savepoint")
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as http:
                await check_stats(conn, http)
    finally:
        await engine.dispose()


async def check_stats(conn, http):
    empty = (await http.get(PATH)).json()
    assert empty == dict(period="30d", audioHoursTranscribed=0, jobsCompleted=0, jobsFailed=0,
                         failuresByReason={}, jobsByLlmMode={"INTERNAL": 0, "EXTERNAL_API": 0})
    # Cuộc họp A có đoạn lồng nhau, giao nhau và khoảng lặng. B trùng mốc với A.
    await conn.execute(text("""INSERT INTO transcript_segments VALUES
        (UUID(),:m,:start,:end,:status,TIMESTAMPADD(DAY,:age,UTC_TIMESTAMP(6)))"""), [
        dict(m=mid, start=start*60000, end=end*60000, status=status, age=age)
        for mid, start, end, status, age in [
            ("A", 0, 30, "FINAL", -1), ("A", 1, 5, "FINAL", -1), ("A", 10, 40, "FINAL", -1),
            ("A", 50, 60, "FINAL", -1), ("B", 0, 10, "FINAL", -1), ("B", 0, 60, "DUPLICATE", -1),
            ("C", 0, 30, "FINAL", -8), ("D", 0, 60, "FINAL", -31),
            ("E", 0, 60, "FINAL", -91), ("F", 0, 60, "FINAL", 1),
        ]])
    await conn.execute(text("""INSERT INTO processing_jobs VALUES
        (:status,:mode,:reason,TIMESTAMPADD(DAY,:age,UTC_TIMESTAMP(6)))"""), [
        dict(status=status, mode=mode, reason=reason, age=age)
        for status, mode, reason, age in [
            ("COMPLETED", "INTERNAL", None, -2), ("PENDING", "INTERNAL", None, None),
            ("FAILED", "EXTERNAL_API", "LLM_UNAVAILABLE", -6),
            ("FAILED", "INTERNAL", "LLM_UNAVAILABLE", -10),
            ("FAILED", "INTERNAL", "TRANSCRIPTION_FAILED", -50),
            ("COMPLETED", "EXTERNAL_API", None, -91), ("COMPLETED", "INTERNAL", None, 1),
        ]])
    for period, hours, failed in [("7d", 1, 1), ("30d", 1.5, 2), ("90d", 2.5, 3)]:
        data = (await http.get(PATH, params={"period": period})).json()
        assert data["period"] == period and data["audioHoursTranscribed"] == hours
        assert data["jobsCompleted"] == 1 and data["jobsFailed"] == failed
        assert data["jobsByLlmMode"] == {"INTERNAL": failed, "EXTERNAL_API": 1}
        expected = {"LLM_UNAVAILABLE": min(2, failed)}
        if failed == 3:
            expected["TRANSCRIPTION_FAILED"] = 1
        assert data["failuresByReason"] == expected
