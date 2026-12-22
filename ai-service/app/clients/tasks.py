"""Việc đã xử lý của cuộc họp, chỉ dùng khi trích xuất lại (UC-SUM-04 A1)."""
from typing import Literal

import httpx
from pydantic import BaseModel, Field, TypeAdapter

from app.clients.service_token import ServiceTokenProvider
from app.config import Settings
from app.summary.provider import Failure


class ExistingTask(BaseModel):
    title: str = Field(min_length=3, max_length=200)
    status: Literal["OPEN", "IN_PROGRESS", "DONE", "REJECTED", "CANCELLED"]


TASKS = TypeAdapter(list[ExistingTask])


class TaskClient:
    def __init__(self, settings: Settings, tokens: ServiceTokenProvider):
        self.tokens = tokens
        self.http = httpx.AsyncClient(base_url=settings.task_service_url, timeout=httpx.Timeout(5, connect=2))

    async def existing(self, meeting_id: str) -> list[ExistingTask]:
        # Không giả định danh sách rỗng khi task-service lỗi: có thể tạo lại cả việc đã bị loại.
        try:
            for attempt in range(2):
                token = await self.tokens.get_token()
                response = await self.http.get("/internal/tasks", params={"meetingId": meeting_id},
                                               headers={"Authorization": f"Bearer {token}"})
                if response.status_code == 401 and attempt == 0:
                    self.tokens.invalidate()
                    continue
                response.raise_for_status()
                return TASKS.validate_json(response.content)
        except httpx.HTTPStatusError as error:
            code = error.response.status_code
            raise Failure("EXTRACTION_FAILED", code in (408, 429) or code >= 500) from None
        except httpx.RequestError:
            raise Failure("EXTRACTION_FAILED", True) from None
