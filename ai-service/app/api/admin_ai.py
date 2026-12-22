"""SCR-19. Quyền ADMIN được kiểm tại cả Gateway và ai-service."""
import asyncio
from typing import Annotated, Literal

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictInt
from sqlalchemy.exc import IntegrityError

from app import ai_settings as store
from app.ai_stats import usage
from app.config import Settings, get_settings
from app.errors import BusinessError
from app.retention import reschedule, retention_days
from app.security import Actor, require_admin, require_service
from app.summary.provider import ExternalApi

Admin = Annotated[Actor, Depends(require_admin)]
Config = Annotated[Settings, Depends(get_settings)]
router = APIRouter(prefix="/api/v1/admin/ai")


internal_router = APIRouter()


@internal_router.get("/internal/audio-retention", dependencies=[Depends(require_service("SVC_MEETING"))])
async def audio_retention(request: Request):
    async with request.app.state.sessions() as db:
        return {"audioRetentionDays": await retention_days(db)}


@router.get("/stats", dependencies=[Depends(require_admin)])
async def admin_ai_stats(request: Request, period: Literal["7d", "30d", "90d"] = "30d"):
    async with request.app.state.sessions() as db:
        return await usage(db, period)


class Input(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)


class External(Input):
    enabled: StrictBool
    provider: str | None = Field(None, max_length=30)
    model: str | None = Field(None, max_length=100)


class Internal(Input):
    enabled: StrictBool
    baseUrl: str | None = Field(None, max_length=300)
    model: str | None = Field(None, max_length=100)


class Stt(Input):
    model: str = Field(min_length=1, max_length=50)


class Versions(Input):
    summary: str = Field(min_length=1, max_length=30)
    extraction: str = Field(min_length=1, max_length=30)


class Update(Input):
    externalApi: External
    internal: Internal
    stt: Stt
    promptVersions: Versions
    audioRetentionDays: StrictInt = Field(ge=0, le=30)
    version: StrictInt = Field(ge=0)
    confirmDespiteTestFailure: StrictBool = False

    def checked(self, models, versions):
        external, internal = self.externalApi, self.internal
        provider = (external.provider or "").lower() or None
        base = store.internal_url(internal.baseUrl)
        if (external.enabled and (provider not in ExternalApi.bases or not external.model)
                or internal.enabled and (not base or not internal.model)
                or internal.baseUrl and not base):
            raise BusinessError(400, "VALIDATION_ERROR", "Kiểm tra nhà cung cấp, model và địa chỉ LLM")
        if self.stt.model not in models:
            raise BusinessError(400, "STT_MODEL_NOT_INSTALLED", "Model STT chưa được cài")
        if (versions.get(self.promptVersions.summary) != "SUMMARY"
                or versions.get(self.promptVersions.extraction) != "EXTRACTION"):
            raise BusinessError(400, "PROMPT_VERSION_NOT_FOUND", "Sai phiên bản prompt")
        return dict(external_enabled=external.enabled, external_provider=provider, external_model=external.model or None,
                    internal_enabled=internal.enabled, internal_base_url=base, internal_model=internal.model or None,
                    stt_model=self.stt.model, summary_prompt_version=self.promptVersions.summary,
                    extraction_prompt_version=self.promptVersions.extraction, audio_retention_days=self.audioRetentionDays)


class TestMode(Input):
    mode: Literal["EXTERNAL_API", "INTERNAL"]


@router.get("/settings")
async def get_ai_settings(request: Request, admin: Admin, settings: Config):
    async with request.app.state.sessions() as db:
        config = await store.current(db) or store.defaults(settings)
        versions = await store.catalog(db)
    models = await asyncio.to_thread(store.installed_models, settings.stt_model)
    return store.view(config, settings, models, versions)


@router.post("/settings/test")
async def test_llm(body: TestMode, request: Request, admin: Admin, settings: Config):
    sessions = request.app.state.sessions
    async with sessions() as db:
        config = await store.current(db) or store.defaults(settings)
    result = await store.probe(body.mode, config, settings)
    async with sessions.begin() as db:
        await store.audit(db, admin, "LLM_TESTED", result)
    return result


@router.put("/settings")
async def update_ai_settings(body: Update, request: Request, admin: Admin, settings: Config):
    sessions = request.app.state.sessions
    async with sessions() as db:
        previous = await store.current(db)
        current = previous or store.defaults(settings)
        if current["version"] != body.version:
            raise store.conflict()
        versions = await store.catalog(db)
    models = await asyncio.to_thread(store.installed_models, settings.stt_model)
    proposed = body.checked(models, versions)
    results = await asyncio.gather(*(store.probe(mode, proposed, settings) for mode in store.MODES
                                     if proposed[store.PREFIX[mode] + "_enabled"]))
    if any(not item["ok"] for item in results) and not body.confirmDespiteTestFailure:
        raise BusinessError(409, "LLM_TEST_FAILED", "Gọi thử LLM thất bại", testResults=results)
    changed_days = current["audio_retention_days"] != body.audioRetentionDays
    try:
        async with sessions.begin() as db:
            saved = await store.save(db, admin, previous, proposed, body.version, results)
            if changed_days:
                await reschedule(db, body.audioRetentionDays,
                                 legacy_only=body.audioRetentionDays > current["audio_retention_days"])
            await store.audit(db, admin, "SETTINGS_UPDATED", dict(
                before={field: current[field] for field in store.FIELDS}, after=proposed,
                version=saved["version"], testResults=results, confirmed=body.confirmDespiteTestFailure))
    except IntegrityError as exc:
        if exc.orig.args[0] == 1062:
            raise store.conflict() from None
        raise
    if changed_days and hasattr(request.app.state, "retention_wakeup"):
        request.app.state.retention_wakeup.set()
    return store.view(saved, settings, models, versions)
