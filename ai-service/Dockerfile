# syntax=docker/dockerfile:1
# Build: docker build -t meetmate/ai-service ./ai-service
# Phase 1 dùng image slim, chạy CPU. Phase 2 (STT trên GPU, C16) đổi base sang image có CUDA runtime và cuDNN.
FROM python:3.11-slim
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1
WORKDIR /app
COPY requirements.txt .
RUN --mount=type=cache,target=/root/.cache/pip pip install -r requirements.txt
COPY alembic.ini .
COPY alembic ./alembic
COPY app ./app
RUN useradd --create-home --uid 10001 meetmate && mkdir -p /models && chown meetmate /models
USER meetmate
EXPOSE 8080
# Migration chạy trước khi nhận request; schema lỗi thì container dừng ngay.
CMD ["sh", "-c", "alembic upgrade head && exec uvicorn app.main:app --host 0.0.0.0 --port 8080 --no-access-log"]
