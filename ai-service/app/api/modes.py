"""UC-TEAM-07. Chỉ công bố trạng thái, không đưa cấu hình nhà cung cấp ra ngoài."""
import json
from typing import Annotated

from fastapi import APIRouter, Depends, Request

from app.ai_settings import MODES, PREFIX, current, defaults
from app.config import Settings, get_settings
from app.security import current_actor, require_service

router = APIRouter()


def availability(mode, config):
    prefix = PREFIX[mode]
    last = config.get(prefix + "_last_test")
    if isinstance(last, (str, bytes)):
        last = json.loads(last)
    healthy = isinstance(last, dict) and last.get("mode") == mode and last.get("ok") is True
    return dict(mode=mode, enabled=bool(config[prefix + "_enabled"]), healthy=healthy)


@router.get("/api/v1/ai/llm-modes", dependencies=[Depends(current_actor)])
@router.get("/internal/llm-modes", dependencies=[Depends(require_service("SVC_TEAM"))])
async def llm_modes(request: Request, settings: Annotated[Settings, Depends(get_settings)]):
    async with request.app.state.sessions() as db:
        config = await current(db) or defaults(settings)
    return [availability(mode, config) for mode in MODES]
