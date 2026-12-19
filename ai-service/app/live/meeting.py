from uuid import UUID

import httpx

from app.clients.service_token import ServiceTokenProvider
from app.live.protocol import AudioError


class MeetingClient:
    def __init__(self, settings):
        self.tokens = ServiceTokenProvider(settings)
        self.http = httpx.AsyncClient(base_url=settings.meeting_service_url, timeout=httpx.Timeout(5, connect=2))

    async def _get(self, path: str):
        for attempt in range(2):
            token = await self.tokens.get_token()
            response = await self.http.get(path, headers={"Authorization": f"Bearer {token}"})
            if response.status_code == 401 and attempt == 0:
                self.tokens.invalidate()
                continue
            if response.status_code == 404:
                raise AudioError("FORBIDDEN")
            response.raise_for_status()
            return response.json()

    async def participant(self, meeting: UUID, user: UUID):
        info = await self._get(f"/internal/meetings/{meeting}/participants/{user}")
        if UUID(info["meetingId"]) != meeting or UUID(info["userId"]) != user:
            raise AudioError("FORBIDDEN")
        return info

    async def detail(self, meeting: UUID):
        result = await self._get(f"/internal/meetings/{meeting}")
        if UUID(result["meetingId"]) != meeting:
            raise AudioError("FORBIDDEN")
        return result
