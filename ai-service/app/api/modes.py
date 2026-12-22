"""UC-TEAM-07. Chỉ công bố trạng thái, không đưa cấu hình nhà cung cấp ra ngoài."""
import json
from typing import Annotated

from fastapi import APIRouter, Depends, Request
from sqlalchemy import text

from app.config import Settings, get_settings
from app.security import current_actor, require_service
from app.summary.provider import Failure, provider_for

router = APIRouter()


def availability(mode, config, settings):
    if config is None:
        # Trước khi admin lưu cấu hình, dùng cùng điều kiện với worker. Không gọi LLM.
        try:
            provider_for(mode, settings, None)
            enabled = True
        except Failure:
            enabled = False
        healthy = False
    else:
        prefix = "external" if mode == "EXTERNAL_API" else "internal"
        enabled = bool(config[prefix + "_enabled"])
        last = config[prefix + "_last_test"]
        if isinstance(last, (str, bytes)):
            last = json.loads(last)
        healthy = isinstance(last, dict) and last.get("mode") == mode and last.get("ok") is True
    return dict(mode=mode, enabled=enabled, healthy=healthy)


@router.get("/api/v1/ai/llm-modes", dependencies=[Depends(current_actor)])
@router.get("/internal/llm-modes", dependencies=[Depends(require_service("SVC_TEAM"))])
async def llm_modes(request: Request, settings: Annotated[Settings, Depends(get_settings)]):
    async with request.app.state.sessions() as db:
        config = (await db.execute(text("""SELECT external_enabled, external_last_test,
            internal_enabled, internal_last_test FROM ai_settings WHERE config_key='global'"""))).mappings().first()
    return [availability(mode, config, settings) for mode in ("EXTERNAL_API", "INTERNAL")]
