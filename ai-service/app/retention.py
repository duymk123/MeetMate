"""UC-ADM-04. Mốc hết hạn trong MySQL chặn nghe lại kể cả khi MinIO tạm ngừng."""
import asyncio
import logging
from uuid import UUID

from minio.commonconfig import ENABLED, Filter, Tag, Tags
from minio.deleteobjects import DeleteObject
from minio.lifecycleconfig import Expiration, LifecycleConfig, Rule
from minio.xml import marshal
from sqlalchemy import text

log = logging.getLogger(__name__)
RULE_ID = "meetmate-expired-audio"
TAG = "meetmate-expired"
INTERVAL = 60


async def retention_days(db):
    # Cùng thứ tự khóa với PUT settings trước khi cập nhật meeting_contexts.
    days = await db.scalar(text("SELECT audio_retention_days FROM ai_settings WHERE config_key='global' FOR SHARE"))
    return 7 if days is None else days


async def reschedule(db, days, *, legacy_only=False):
    # Không gia hạn quá điều khoản đã đồng ý. Lúc khởi động chỉ bù cho bản ghi cũ.
    # Hạn 0 (xóa khi xử lý xong) không được đổi lại thành hạn dương.
    # Không mở lại audio đã hết hạn, kể cả khi lần xóa trước chưa thành công.
    await db.execute(text("""UPDATE meeting_contexts m
        LEFT JOIN processing_jobs j ON j.meeting_id=m.meeting_id
        SET m.audio_expires_at=CASE
            WHEN :days>0 THEN TIMESTAMPADD(DAY,:days,m.ended_at)
            WHEN j.status='COMPLETED' THEN UTC_TIMESTAMP(6)
            ELSE NULL END
        WHERE m.status='ENDED' AND m.audio_purged_at IS NULL
        AND (m.audio_expires_at IS NULL OR m.audio_expires_at>UTC_TIMESTAMP(6))
        AND (m.audio_retention_days IS NULL OR (:legacy=FALSE AND m.audio_retention_days>0
            AND m.audio_expires_at IS NOT NULL
            AND (:days=0 OR TIMESTAMPADD(DAY,:days,m.ended_at)<m.audio_expires_at)))"""),
        {"days": days, "legacy": legacy_only})


def sync_lifecycle(objects, days):
    # Lifecycle tính từ lúc ghi object, không phải ended_at. Chỉ áp dụng cho dữ liệu
    # đã đến hạn mà MinIO báo lỗi khi xóa. Mức 0 được worker xử lý ngay, S3 cần >= 1.
    client, bucket = objects.client, objects.bucket
    current = client.get_bucket_lifecycle(bucket)
    rules = [r for r in current.rules if r.rule_id != RULE_ID] if current else []
    rules.append(Rule(ENABLED, rule_id=RULE_ID, rule_filter=Filter(tag=Tag(TAG, "true")),
                      expiration=Expiration(days=max(1, days))))
    desired = LifecycleConfig(rules)
    if not current or marshal(current) != marshal(desired):
        client.set_bucket_lifecycle(bucket, desired)


def remove_audio(objects, meeting, recording):
    client, bucket = objects.client, objects.bucket
    mid = str(UUID(meeting))

    def keys():
        if recording:
            if not recording.object_key.startswith(f"recordings/{UUID(recording.id)}/"):
                raise ValueError("File nhập không đúng thư mục")
            yield DeleteObject(recording.object_key)
        # Tìm cả PCM đã ghi trước khi transaction audio_chunks bị gián đoạn.
        for prefix in (f"audio/{mid}/", f"playback/{mid}/"):
            for obj in client.list_objects(bucket, prefix=prefix, recursive=True):
                yield DeleteObject(obj.object_name)

    # SDK chia lô 1000 object. Phải đọc hết iterator để phát hiện lỗi từng key.
    failed = False
    for error in client.remove_objects(bucket, keys()):
        if error.code in ("NoSuchKey", "NoSuchObject"):
            continue
        failed = True
        tags = client.get_object_tags(bucket, error.name) or Tags.new_object_tags()
        tags[TAG] = "true"
        client.set_object_tags(bucket, error.name, tags)
    if failed:
        raise RuntimeError("MinIO chưa xóa hết audio")


async def purge_due(sessions, objects):
    # Phân trang theo thứ tự cố định để một cuộc họp lỗi không chặn những cuộc họp sau.
    after = ""
    while True:
        async with sessions() as db:
            rows = (await db.execute(text("""SELECT m.meeting_id,r.id,r.object_key
                FROM meeting_contexts m
                LEFT JOIN recordings r ON r.meeting_id=m.meeting_id AND r.status='USED'
                WHERE m.status='ENDED' AND m.audio_purged_at IS NULL
                AND m.audio_expires_at<=UTC_TIMESTAMP(6) AND m.meeting_id>:after
                ORDER BY m.meeting_id LIMIT 50"""), {"after": after})).all()
        if not rows:
            return
        for row in rows:
            after = row.meeting_id
            try:
                # Không giữ khóa MySQL khi chờ MinIO. Xóa lại object đã mất cũng thành công.
                await asyncio.to_thread(remove_audio, objects, after, row if row.id else None)
                async with sessions.begin() as db:
                    changed = await db.execute(text("""UPDATE meeting_contexts
                        SET audio_purged_at=UTC_TIMESTAMP(6),updated_at=UTC_TIMESTAMP(6)
                        WHERE meeting_id=:m AND status='ENDED' AND audio_purged_at IS NULL
                        AND audio_expires_at<=UTC_TIMESTAMP(6)"""), {"m": after})
                    if changed.rowcount:
                        await db.execute(text("DELETE FROM audio_chunks WHERE meeting_id=:m"), {"m": after})
            except Exception as exc:
                log.warning("Chưa dọn hết audio, sẽ thử lại (%s)", type(exc).__name__)


async def run_retention(sessions, objects, wakeup):
    first = True
    synced_days = None
    while True:
        wakeup.clear()
        try:
            async with sessions.begin() as db:
                days = await retention_days(db)
                if first:
                    # Bao gồm cuộc họp đã kết thúc trước khi triển khai NAM-17.
                    await reschedule(db, days, legacy_only=True)
            first = False
            await purge_due(sessions, objects)
            if days != synced_days:
                await asyncio.to_thread(sync_lifecycle, objects, days)
                synced_days = days
        except Exception as exc:
            log.warning("Chưa hoàn tất dọn audio hoặc đồng bộ lifecycle (%s)", type(exc).__name__)
        try:
            await asyncio.wait_for(wakeup.wait(), timeout=INTERVAL)
        except TimeoutError:
            synced_days = None
