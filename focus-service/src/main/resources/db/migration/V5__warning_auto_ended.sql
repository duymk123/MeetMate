-- TRUE: ended_at do server đặt lúc đóng phiên, không phải do máy người dùng báo. Máy mất mạng rồi nối lại được phép
-- báo lại mốc sớm hơn (UC-FOCUS-04 A1), để thời gian đã quay lại cuộc họp không bị tính là mất tập trung.
ALTER TABLE focus_warnings ADD COLUMN auto_ended BOOLEAN NOT NULL DEFAULT FALSE AFTER ended_at;
ALTER TABLE focus_warnings ADD CONSTRAINT ck_focus_warnings_auto_ended CHECK (auto_ended = FALSE OR ended_at IS NOT NULL);
