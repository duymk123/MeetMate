"""Token client_credentials của meetmate-ai-service để gọi /internal/** của service khác. Cache tới 30 giây trước
khi hết hạn. Không log token."""
import asyncio
import time

import httpx

from app.config import Settings


class ServiceTokenProvider:
    def __init__(self, settings: Settings) -> None:
        self._settings = settings
        self._token: str | None = None
        self._refresh_at = 0.0
        self._lock = asyncio.Lock()

    async def get_token(self) -> str:
        async with self._lock:
            if self._token and time.monotonic() < self._refresh_at:
                return self._token
            async with httpx.AsyncClient(timeout=httpx.Timeout(5.0, connect=2.0)) as client:
                response = await client.post(self._settings.keycloak_token_uri, data={
                    "grant_type": "client_credentials",
                    "client_id": self._settings.ai_service_client_id,
                    "client_secret": self._settings.ai_service_client_secret,
                })
            response.raise_for_status()
            body = response.json()
            token, lifetime = body.get("access_token"), body.get("expires_in")
            if not isinstance(token, str) or not token or not isinstance(lifetime, int) or lifetime <= 0:
                raise RuntimeError("Invalid service token response")
            self._token = token
            self._refresh_at = time.monotonic() + max(0, lifetime - 30)
            return token

    def invalidate(self) -> None:
        self._token = None
        self._refresh_at = 0.0
