"""Format lỗi thống nhất {code, message, timestamp, path} (docs/api/README.md). Lỗi không lường trước trả
INTERNAL_ERROR, chi tiết chỉ vào log."""
import logging
from datetime import datetime, timezone
from typing import Any

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

log = logging.getLogger("meetmate.ai.errors")

STATUS_CODES = {400: "VALIDATION_ERROR", 401: "UNAUTHORIZED", 403: "FORBIDDEN", 404: "NOT_FOUND",
                405: "METHOD_NOT_ALLOWED", 409: "CONFLICT", 429: "RATE_LIMITED", 503: "SERVICE_UNAVAILABLE"}


class BusinessError(Exception):
    """Lỗi nghiệp vụ có mã ổn định; extra ghi phẳng vào body (remainingAttempts, retryAfterSeconds...)."""

    def __init__(self, status: int, code: str, message: str, **extra: Any) -> None:
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message
        self.extra = extra


def error_body(code: str, message: str, path: str, **extra: Any) -> dict[str, Any]:
    timestamp = datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")
    return {"code": code, "message": message, "timestamp": timestamp, "path": path, **extra}


def install(app: FastAPI) -> None:
    @app.exception_handler(BusinessError)
    async def business(request: Request, error: BusinessError) -> JSONResponse:
        return JSONResponse(error_body(error.code, error.message, request.url.path, **error.extra), error.status)

    @app.exception_handler(RequestValidationError)
    async def validation(request: Request, error: RequestValidationError) -> JSONResponse:
        fields = [{"field": ".".join(str(p) for p in item["loc"][1:]), "code": item["type"].upper(),
                   "message": item["msg"]} for item in error.errors()]
        return JSONResponse(error_body("VALIDATION_ERROR", "Invalid request", request.url.path, fieldErrors=fields), 400)

    @app.exception_handler(StarletteHTTPException)
    async def http(request: Request, error: StarletteHTTPException) -> JSONResponse:
        code = STATUS_CODES.get(error.status_code, "INTERNAL_ERROR" if error.status_code >= 500 else "BAD_REQUEST")
        message = {404: "Resource not found", 405: "Method not allowed"}.get(error.status_code, str(error.detail))
        headers = getattr(error, "headers", None)
        return JSONResponse(error_body(code, message, request.url.path), error.status_code, headers=headers)

    @app.exception_handler(Exception)
    async def unexpected(request: Request, error: Exception) -> JSONResponse:
        log.error("Unexpected error on %s", request.url.path, exc_info=error)
        return JSONResponse(error_body("INTERNAL_ERROR", "Unexpected error", request.url.path), 500)
