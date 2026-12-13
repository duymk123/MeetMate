"""Health giống actuator của service Java để compose và Gateway kiểm cùng một kiểu."""
from fastapi import APIRouter
from fastapi.responses import JSONResponse
from sqlalchemy import text

from app.db import engine

router = APIRouter()


@router.get("/actuator/health", include_in_schema=False)
async def health() -> JSONResponse:
    try:
        async with engine.connect() as connection:
            await connection.execute(text("SELECT 1"))
    except Exception:  # noqa: BLE001 - chỉ báo trạng thái, không lộ lỗi
        return JSONResponse({"status": "DOWN"}, 503)
    return JSONResponse({"status": "UP"})
