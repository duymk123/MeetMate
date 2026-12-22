-- C13. NULL là cuộc họp chưa đọc chính sách mới hoặc cuộc họp cũ.
ALTER TABLE meetings ADD COLUMN audio_retention_days INT NULL,
  ADD CONSTRAINT chk_meetings_audio_days CHECK (audio_retention_days BETWEEN 0 AND 30);
