# syntax=docker/dockerfile:1
# Build: docker build -t meetmate/ai-service ./ai-service
# C16: cùng phiên bản PyTorch với requirements.txt. Compose mặc định vẫn dùng CPU.
FROM pytorch/pytorch:2.5.1-cuda12.4-cudnn9-runtime
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1
WORKDIR /app
ENV LD_LIBRARY_PATH=/opt/conda/lib:/opt/conda/lib/python3.11/site-packages/nvidia/cublas/lib:/opt/conda/lib/python3.11/site-packages/nvidia/cudnn/lib:${LD_LIBRARY_PATH}
RUN apt-get update && apt-get install -y --no-install-recommends libsndfile1 ffmpeg && rm -rf /var/lib/apt/lists/*
COPY requirements.txt .
RUN --mount=type=cache,target=/root/.cache/pip pip install -r requirements.txt
# Wheel ninja 1.11.1.1 trong image gốc có nhãn manylinux bị pip check từ chối.
RUN --mount=type=cache,target=/root/.cache/pip pip install --only-binary=:all: ninja==1.13.0 && pip check
COPY alembic.ini .
COPY alembic ./alembic
COPY app ./app
RUN useradd --create-home --uid 10001 meetmate && mkdir -p /models && chown meetmate /models
USER meetmate
EXPOSE 8080
# Migration chạy trước khi nhận request; schema lỗi thì container dừng ngay.
CMD ["sh", "-c", "alembic upgrade head && exec uvicorn app.main:app --host 0.0.0.0 --port 8080 --no-access-log"]
