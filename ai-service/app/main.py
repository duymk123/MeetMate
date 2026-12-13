"""ai-service: STT, phiên âm, tóm tắt, trích xuất công việc, hỏi đáp (SYSTEM-OVERVIEW mục 6).

Phase 1 chỉ có khung: cấu hình, xác minh JWT, format lỗi, migration, outbox. Router nghiệp vụ thêm theo phase.
"""
import asyncio
import contextlib
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app import errors
from app.api import health
from app.config import get_settings
from app.db import SessionLocal, engine
from app.messaging.outbox import OutboxPublisher

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s [%(name)s] %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    publisher = OutboxPublisher(SessionLocal, settings.kafka_bootstrap_servers,
                                settings.outbox_publish_interval_seconds)
    task = asyncio.create_task(publisher.run(), name="outbox-publisher")
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task
        await publisher.close()
        await engine.dispose()


app = FastAPI(title="MeetMate ai-service", version="0.1.0", lifespan=lifespan,
              docs_url=None, redoc_url=None, openapi_url=None)
errors.install(app)
app.include_router(health.router)
