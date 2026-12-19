-- Mỗi người chỉ có một phiên mỗi cuộc họp, nên khoảng rời phòng rồi vào lại phải ghi riêng để không bị tính là
-- đang được giám sát (UC-FOCUS-02, docs/database/focus/README.md).
-- SELF: người tham gia tự tạm dừng. ABSENT: rời phòng rồi vào lại, từ closed_at cũ tới lúc mở lại.
ALTER TABLE focus_self_pauses ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'SELF' AFTER session_id;
ALTER TABLE focus_self_pauses ADD CONSTRAINT ck_focus_self_pauses_kind CHECK (kind IN ('SELF','ABSENT'));
ALTER TABLE focus_self_pauses ADD CONSTRAINT ck_focus_self_pauses_absent CHECK (kind <> 'ABSENT' OR resumed_at IS NOT NULL);
