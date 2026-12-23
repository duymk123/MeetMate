-- C18: gọi video ngay trong MeetMate. Cuộc họp đã có giữ kiểu cũ (ứng dụng họp ngoài), nên điều khoản của chúng không đổi.
ALTER TABLE meetings
  ADD COLUMN call_mode VARCHAR(10) NOT NULL DEFAULT 'EXTERNAL' AFTER capture_mode,
  ADD CONSTRAINT chk_meetings_call_mode CHECK (call_mode IN ('EXTERNAL','IN_APP')),
  ADD CONSTRAINT chk_meetings_call_capture CHECK (call_mode = 'EXTERNAL' OR capture_mode = 'PER_DEVICE'),
  ADD CONSTRAINT chk_meetings_call_url CHECK (call_mode = 'EXTERNAL' OR external_meeting_url IS NULL);
