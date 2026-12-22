"""UC-ADM-05. Thống kê toàn hệ thống, không đọc nội dung hay danh tính người nói."""
from datetime import timedelta

from sqlalchemy import text

from app.ai_settings import MODES

# Dùng mốc kết thúc xa nhất của tất cả đoạn trước trong cùng cuộc họp.
# Chỉ so với đoạn liền trước sẽ đếm thừa nếu có nhiều đoạn nằm trong một đoạn dài.
AUDIO_MS = text("""
    WITH spans AS (
        SELECT start_ms, end_ms,
            MAX(end_ms) OVER (
                PARTITION BY meeting_id ORDER BY start_ms, end_ms, id
                ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING
            ) AS previous_end
        FROM transcript_segments
        WHERE status='FINAL' AND created_at BETWEEN :since AND :until
    )
    SELECT COALESCE(SUM(GREATEST(0, end_ms - GREATEST(start_ms, COALESCE(previous_end, 0)))), 0)
    FROM spans
""")

JOBS = text("""
    SELECT status, llm_mode, failure_reason, COUNT(*) AS total
    FROM processing_jobs
    WHERE status IN ('COMPLETED', 'FAILED') AND completed_at BETWEEN :since AND :until
    GROUP BY status, llm_mode, failure_reason
""")


async def usage(db, period):
    until = await db.scalar(text("SELECT UTC_TIMESTAMP(6)"))
    bounds = {"since": until - timedelta(days=int(period[:-1])), "until": until}
    duration = await db.scalar(AUDIO_MS, bounds)
    by_mode = dict.fromkeys(MODES, 0)
    failures = {}
    completed = 0
    for row in await db.execute(JOBS, bounds):
        by_mode[row.llm_mode] += row.total
        if row.status == "FAILED":
            failures[row.failure_reason] = failures.get(row.failure_reason, 0) + row.total
        else:
            completed += row.total
    return dict(period=period, audioHoursTranscribed=float(duration) / 3_600_000,
                jobsCompleted=completed, jobsFailed=sum(failures.values()),
                failuresByReason=failures, jobsByLlmMode=by_mode)
