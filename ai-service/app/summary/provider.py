"""Hai chế độ dùng giao thức Chat Completions. Không tự chuyển chế độ khi lỗi."""
import json
import math

import httpx
from jsonschema import Draft7Validator


SCHEMA_RETRY = "\nLần trả lời trước không hợp schema: {}. Trả lại đúng JSON theo schema."


class Failure(Exception):
    def __init__(self, reason, transient=False, retry_after=0):
        self.reason = reason
        self.transient = transient
        # Số giây nhà cung cấp yêu cầu chờ khi hết hạn mức (429).
        self.retry_after = retry_after
        super().__init__(reason)


def retry_seconds(response):
    try:
        return min(120, max(0, math.ceil(float(response.headers.get("retry-after", 0)))))
    except (ValueError, OverflowError):
        return 0


class LlmProvider:
    def __init__(self, base, model, settings, key=None):
        self.url = base.rstrip("/") + "/chat/completions"
        self.model = model
        self.headers = {"Authorization": "Bearer " + key} if key else {}
        self.limit = settings.llm_context_tokens
        self.reserve = settings.llm_output_tokens
        self.overlap = settings.summary_chunk_overlap_segments
        self.input_tokens = self.output_tokens = 0
        # gpt-oss suy luận trước khi trả lời và tính vào max_tokens: để mức mặc định thì JSON bị cắt giữa chừng.
        self.extra = {"reasoning_effort": "low"} if "gpt-oss" in model else {}

    def fits(self, system, user, schema):
        # Ước lượng bảo thủ cho văn bản tiếng Việt khi chưa có tokenizer.
        return len(system) + len(user) + len(json.dumps(schema)) + 512 <= 2 * (self.limit - self.reserve)

    async def generate(self, system, user, schema):
        validator = Draft7Validator(schema)
        name = "extraction" if "items" in schema.get("properties", {}) else "summary"
        async with httpx.AsyncClient(timeout=60, trust_env=False) as client:
            for _ in range(2):
                if not self.fits(system, user, schema):
                    raise Failure("LLM_UNAVAILABLE")
                body = dict(model=self.model, temperature=0, max_tokens=self.reserve, **self.extra,
                            messages=[dict(role="system", content=system), dict(role="user", content=user)],
                            response_format=dict(type="json_schema", json_schema=dict(name=name, schema=schema)))
                try:
                    response = await client.post(self.url, headers=self.headers, json=body)
                    if response.status_code in (400, 422) and "response_format" in response.text:
                        # Một số máy chủ nội bộ chỉ hỗ trợ JSON qua hướng dẫn trong prompt.
                        body.pop("response_format")
                        response = await client.post(self.url, headers=self.headers, json=body)
                    if response.status_code == 400 and "json_validate_failed" in response.text:
                        # Groq kiểm JSON trước khi trả về: coi như câu trả lời sai schema, hỏi lại một lần.
                        user += SCHEMA_RETRY.format("JSON")
                        continue
                    response.raise_for_status()
                except httpx.HTTPStatusError as exc:
                    code = exc.response.status_code
                    raise Failure("LLM_UNAVAILABLE", code in (408, 429) or code >= 500,
                                  retry_seconds(exc.response)) from None
                except httpx.RequestError:
                    raise Failure("LLM_UNAVAILABLE", True) from None
                try:
                    data = response.json()
                    usage = data.get("usage") or {}
                    self.input_tokens += usage.get("prompt_tokens", 0)
                    self.output_tokens += usage.get("completion_tokens", 0)
                    result = json.loads(data["choices"][0]["message"]["content"])
                    error = next(validator.iter_errors(result), None)
                    if not error:
                        return result
                    detail = error.validator
                except (ValueError, KeyError, TypeError, IndexError, AttributeError):
                    detail = "JSON"
                user += SCHEMA_RETRY.format(detail)
        raise Failure("LLM_UNAVAILABLE")


class ExternalApi(LlmProvider):
    bases = {"openai": "https://api.openai.com/v1", "groq": "https://api.groq.com/openai/v1"}

    def __init__(self, settings, config):
        provider = config["external_provider"] if config else settings.llm_provider
        model = config["external_model"] if config else settings.llm_model
        base = self.bases.get((provider or "").lower())
        if not base or not model or not settings.llm_api_key:
            raise Failure("LLM_MODE_UNAVAILABLE" if config else "LLM_UNAVAILABLE")
        super().__init__(base, model, settings, settings.llm_api_key)


class Internal(LlmProvider):
    def __init__(self, settings, config):
        base = config["internal_base_url"] if config else settings.llm_internal_base_url
        model = config["internal_model"] if config else settings.llm_internal_model
        if not base or not model:
            raise Failure("LLM_MODE_UNAVAILABLE")
        super().__init__(base, model, settings)


def provider_for(mode, settings, config):
    if mode == "INTERNAL" and (not config or config["internal_enabled"]):
        return Internal(settings, config)
    if mode == "EXTERNAL_API" and (not config or config["external_enabled"]):
        return ExternalApi(settings, config)
    raise Failure("LLM_MODE_UNAVAILABLE")
