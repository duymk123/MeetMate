-- Khoảng tạm dừng của cuộc họp, chép từ pauses của meeting.ended: [{"pausedAtMs": .., "resumedAtMs": ..}].
-- Cần khi tính lại báo cáo lúc chủ trì bỏ một cảnh báo (UC-FOCUS-08, docs/architecture/focus-engine.md).
ALTER TABLE meeting_focus_policies ADD COLUMN meeting_pauses JSON NULL AFTER meeting_ended_at;
