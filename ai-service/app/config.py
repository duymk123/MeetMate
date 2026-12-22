"""Cấu hình ai-service đọc từ biến môi trường. Mặc định trỏ về cổng host khi chạy ngoài Docker
(docs/local-development.md, mục "Cách 2"). Không log giá trị secret."""
from datetime import time
from functools import lru_cache

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=("../.env", ".env"), env_file_encoding="utf-8", extra="ignore")

    db_url: str = "mysql+aiomysql://root:root@localhost:33107/meetmate_ai"
    kafka_bootstrap_servers: str = "localhost:29092"
    outbox_publish_interval_seconds: float = 1.0

    keycloak_issuer: str = "http://localhost:8180/realms/meetmate"
    keycloak_jwk_set_uri: str = "http://localhost:8180/realms/meetmate/protocol/openid-connect/certs"
    keycloak_token_uri: str = "http://localhost:8180/realms/meetmate/protocol/openid-connect/token"
    meetmate_jwt_audience: str = "meetmate-api"
    meetmate_role_claim: str = "realm_access.roles"
    # azp được gọi /internal/** của ai-service và role cấp cho nó, theo x-allowed-callers trong OpenAPI.
    # Không thêm meetmate-auth-service: token người dùng cũng mang azp đó (C08).
    internal_clients: dict[str, str] = Field(default_factory=lambda: {
        "meetmate-meeting-service": "SVC_MEETING",
        "meetmate-team-service": "SVC_TEAM",
    })

    ai_service_client_id: str = "meetmate-ai-service"
    ai_service_client_secret: str = "meetmate-ai-service-dev-secret"
    task_service_url: str = "http://localhost:8084"
    extraction_default_due_time: time = time(17)
    meeting_service_url: str = "http://localhost:8083"
    team_service_url: str = "http://localhost:8082"

    minio_endpoint: str = "localhost:9000"
    minio_public_endpoint: str = ""
    minio_access_key: str = "meetmate"
    minio_secret_key: str = "meetmate_dev_password"
    minio_audio_bucket: str = "meetmate-audio"

    # C04: để trống thì chức năng LLM trả LLM_UNAVAILABLE.
    llm_provider: str = ""
    llm_context_tokens: int = Field(default=16384, ge=2048)
    llm_output_tokens: int = Field(default=2048, ge=256)
    qa_max_excerpts: int = Field(default=12, ge=1)
    summary_chunk_overlap_segments: int = Field(default=2, ge=0)
    llm_model: str = ""
    llm_api_key: str = ""
    llm_internal_base_url: str = ""
    llm_internal_model: str = ""

    # C16: nạp model khi có tiếng nói. Compose GPU đặt stt_device=cuda.
    stt_model: str = "small"
    stt_device: str = "cpu"
    stt_compute_type: str = "int8"
    diarization_device: str = "cpu"
    hf_token: str = ""


@lru_cache
def get_settings() -> Settings:
    return Settings()
