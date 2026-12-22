"""UC-ADM-02. Cấu hình dùng chung của ai-service, không đưa khóa API vào MySQL."""
import asyncio
import json
import time
from datetime import datetime, timezone
from ipaddress import ip_address
from pathlib import Path
from urllib.parse import urlsplit
from uuid import uuid4

import httpx
from sqlalchemy import text

from app.errors import BusinessError
from app.summary.provider import ExternalApi, Failure, provider_for

MODES = ("EXTERNAL_API", "INTERNAL")
PREFIX = {"EXTERNAL_API": "external", "INTERNAL": "internal"}
FIELDS = ("external_enabled", "external_provider", "external_model", "internal_enabled", "internal_base_url",
          "internal_model", "stt_model", "summary_prompt_version", "extraction_prompt_version", "audio_retention_days")


def internal_url(value):
    """Chỉ nhận URL gốc của API, không nhận thông tin xác thực, tham số hay địa chỉ metadata."""
    if not value:
        return None
    try:
        url = urlsplit(value)
        httpx.URL(value)  # Kiểm thêm bằng chính bộ phân tích URL của client gọi LLM.
        if (url.scheme not in ("http", "https") or not url.hostname or url.username is not None
                or url.query or url.fragment or "\\" in value or any(c.isspace() for c in value)
                or url.port == 0 or url.hostname.rstrip(".") in ("metadata", "metadata.google.internal")):
            return None
        try:
            address = ip_address(url.hostname)
        except ValueError:
            address = None
        if address and (address.is_link_local or address.is_multicast or address.is_unspecified):
            return None
        return value.rstrip("/")
    except (ValueError, httpx.InvalidURL):
        return None


def defaults(settings):
    external = settings.llm_provider.lower() or None
    base = internal_url(settings.llm_internal_base_url)
    return dict(external_enabled=bool(external in ExternalApi.bases and settings.llm_model and settings.llm_api_key),
                external_provider=external, external_model=settings.llm_model or None,
                internal_enabled=bool(base and settings.llm_internal_model), internal_base_url=base,
                internal_model=settings.llm_internal_model or None, stt_model=settings.stt_model,
                summary_prompt_version="summary-v1", extraction_prompt_version="extraction-v1",
                audio_retention_days=7, version=0)


def installed_models(default_model):
    # Ánh xạ tên của faster-whisper 1.1.1. Chỉ đọc cache, không gọi mạng khi mở SCR-19.
    from faster_whisper.utils import _MODELS
    from huggingface_hub import try_to_load_from_cache

    found = {}
    files = ("config.json", "model.bin", "tokenizer.json")
    for model in [default_model, *_MODELS]:
        if not model or len(model) > 50:
            continue
        if Path(model).is_dir():
            paths = [Path(model) / name for name in files]
        else:
            repo = _MODELS.get(model, model)
            paths = [try_to_load_from_cache(repo, name) for name in files]
        if all(isinstance(path, (str, Path)) and Path(path).is_file() for path in paths):
            found.setdefault(Path(paths[0]).resolve(), model)
    return sorted(found.values())


async def current(db):
    row = (await db.execute(text("SELECT * FROM ai_settings WHERE config_key='global'"))).mappings().first()
    return dict(row) if row else None


async def for_job(db, started_at):
    # Worker có thể khởi động lại giữa hai bước. Lấy cấu hình trước lần sửa đầu tiên sau lúc nhận job.
    if started_at is not None:
        change = await db.scalar(text("""SELECT details FROM admin_audit_logs
            WHERE action='SETTINGS_UPDATED' AND created_at>:started
            ORDER BY created_at, id LIMIT 1"""), {"started": started_at})
        if change:
            details = json.loads(change)
            if "before" in details:
                return details["before"]
    return await current(db)


async def catalog(db):
    rows = (await db.execute(text("""SELECT prompt_version,kind FROM prompt_templates
        WHERE kind IN ('SUMMARY','EXTRACTION') ORDER BY prompt_version"""))).all()
    return dict(rows)


def view(config, settings, models, versions):
    external = dict(enabled=bool(config["external_enabled"]), provider=config["external_provider"],
                    model=config["external_model"], apiKeyConfigured=bool(settings.llm_api_key))
    internal = dict(enabled=bool(config["internal_enabled"]), baseUrl=internal_url(config["internal_base_url"]),
                    model=config["internal_model"])
    for prefix, target in (("external", external), ("internal", internal)):
        last = config.get(prefix + "_last_test")
        if last:
            target["lastTest"] = json.loads(last) if isinstance(last, str) else last
    result = dict(externalApi={k: v for k, v in external.items() if v is not None},
                  internal={k: v for k, v in internal.items() if v is not None},
                  stt=dict(model=config["stt_model"], installedModels=models),
                  promptVersions=dict(summary=config["summary_prompt_version"],
                                      extraction=config["extraction_prompt_version"], available=list(versions)),
                  audioRetentionDays=config["audio_retention_days"], version=config["version"])
    if config.get("updated_at"):
        result["updatedAt"] = config["updated_at"].replace(tzinfo=timezone.utc)
    if config.get("updated_by"):
        result["updatedBy"] = config["updated_by"]
    return result


async def probe(mode, config, settings):
    # Gọi thử cả chế độ đang tắt khi admin yêu cầu, không thay đổi trạng thái bật/tắt.
    start = time.monotonic()
    code = None
    try:
        provider = provider_for(mode, settings, config | {PREFIX[mode] + "_enabled": True})
        schema = {"type": "object", "required": ["ok"], "properties": {"ok": {"type": "boolean"}},
                  "additionalProperties": False}
        async with asyncio.timeout(4):
            reply = await provider.generate("Kiểm tra kết nối. Chỉ trả JSON.", 'Trả về {"ok":true}', schema)
        if not reply["ok"]:
            code = "INVALID_RESPONSE"
    except TimeoutError:
        code = "TIMEOUT"
    except Failure as exc:
        code = exc.reason
    return dict(mode=mode, ok=code is None, errorCode=code, latencyMs=round((time.monotonic()-start)*1000),
                testedAt=datetime.now(timezone.utc).isoformat())


async def audit(db, actor, action, details):
    await db.execute(text("""INSERT INTO admin_audit_logs (id,admin_id,action,details,created_at)
        VALUES (:id,:actor,:action,:details,UTC_TIMESTAMP(6))"""),
        dict(id=str(uuid4()), actor=str(actor.user_id), action=action, details=json.dumps(details)))


def conflict():
    return BusinessError(409, "CONCURRENT_UPDATE", "Cấu hình đã thay đổi. Hãy tải lại.")


async def save(db, actor, previous, proposed, version, results):
    values = {key: proposed[key] for key in FIELDS}
    by_mode = {result["mode"]: result for result in results}
    for mode, prefix in PREFIX.items():
        values[prefix + "_last_test"] = json.dumps(by_mode[mode]) if mode in by_mode else None
    values.update(updated_by=str(actor.user_id), version=version + 1)
    # Chỉ nội suy tên cột cố định. Không giữ khóa MySQL khi chờ model trả lời.
    if previous:
        assignments = ",".join(f"{key}=:{key}" for key in values)
        changed = await db.execute(text(f"""UPDATE ai_settings SET {assignments},updated_at=UTC_TIMESTAMP(6)
            WHERE config_key='global' AND version=:old"""), values | {"old": version})
        if not changed.rowcount:
            raise conflict()
    else:
        cols = ",".join(values)
        params = ",".join(":" + key for key in values)
        await db.execute(text(f"""INSERT INTO ai_settings (config_key,{cols},created_at,updated_at)
            VALUES ('global',{params},UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))"""), values)
    return await current(db)
