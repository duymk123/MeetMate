"""ai-service: STT, phiên âm, tóm tắt, trích xuất công việc, hỏi đáp (SYSTEM-OVERVIEW mục 6).

Router audio, consumer sự kiện cuộc họp và publisher outbox dùng chung vòng đời của ứng dụng.
"""
import asyncio
import logging
from contextlib import asynccontextmanager

import httpx
from fastapi import FastAPI

from app import errors
from app.api import audio, health, reprocess, search, transcripts
from app.clients.tasks import TaskClient
from app.config import get_settings
from app.api import recordings
from app.recordings import RecordingStore
from app.retention import run_retention
from app.db import SessionLocal, engine
from app.messaging.outbox import OutboxPublisher
from app.api.questions import router as questions_router
from app.live.events import consume
from app.summary.jobs import run_worker
from app.live.meeting import MeetingClient
from app.api.admin_ai import internal_router as audio_policy_router, router as admin_ai_router
from app.api.modes import router as modes_router
from app.live.playback import clean_playback
from app.live.speech import SpeechEngine
from app.live.store import AudioObjects, AudioStore

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s [%(name)s] %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    publisher = OutboxPublisher(SessionLocal, settings.kafka_bootstrap_servers,
                                settings.outbox_publish_interval_seconds)
    app.state.meetings = MeetingClient(settings)
    app.state.tasks = TaskClient(settings, app.state.meetings.tokens)
    app.state.sessions = SessionLocal
    app.state.audio_store = AudioStore(SessionLocal, AudioObjects(settings))
    app.state.recordings = RecordingStore(app.state.audio_store.objects)
    app.state.teams = httpx.AsyncClient(base_url=settings.team_service_url, timeout=5)
    expired = asyncio.create_task(recordings.cleanup_loop(app.state), name="expired-recordings")
    app.state.speech = SpeechEngine(settings)
    task = asyncio.create_task(publisher.run(), name="outbox-publisher")
    consumer = asyncio.create_task(consume(SessionLocal, settings.kafka_bootstrap_servers), name="meeting-consumer")
    worker = asyncio.create_task(run_worker(app.state, settings), name="summary-worker")
    cleanup = asyncio.create_task(clean_playback(app.state.audio_store.objects), name="playback-cleanup")
    app.state.retention_wakeup = asyncio.Event()
    retention = asyncio.create_task(run_retention(SessionLocal, app.state.audio_store.objects,
                                                  app.state.retention_wakeup), name="audio-retention")
    try:
        yield
    finally:
        jobs = (consumer, task, cleanup, worker, expired, retention)
        for job in jobs:
            job.cancel()
        await asyncio.gather(*jobs, return_exceptions=True)
        await app.state.teams.aclose()
        await app.state.meetings.http.aclose()
        await app.state.tasks.http.aclose()
        await publisher.close()
        await engine.dispose()


app = FastAPI(title="MeetMate ai-service", version="0.1.0", lifespan=lifespan,
              docs_url=None, redoc_url=None, openapi_url=None)
errors.install(app)
app.include_router(health.router)
app.include_router(modes_router)
app.include_router(admin_ai_router)
app.include_router(audio_policy_router)
app.include_router(audio.router)
app.include_router(questions_router)
app.include_router(transcripts.router)
app.include_router(recordings.router)
app.include_router(search.router)
app.include_router(reprocess.router)
