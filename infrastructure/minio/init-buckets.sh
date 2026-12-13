#!/bin/sh
# Tạo bucket MinIO của MeetMate rồi thoát; chạy lại an toàn. Bucket để private, ai-service và
# auth-service trả URL ký tạm thời khi cần tải.
set -eu

mc alias set local "http://minio:9000" "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD"
for bucket in meetmate-audio meetmate-avatars; do
  mc mb --ignore-existing "local/$bucket"
  mc anonymous set none "local/$bucket"
done
echo "MinIO buckets ready"
