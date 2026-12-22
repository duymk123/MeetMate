-- UC-MEET-05 A6: mic, camera của MeetMate trên máy từng người, để danh sách "Trong phòng" hiện đúng.
ALTER TABLE meeting_participants
  ADD COLUMN mic_on BOOLEAN NOT NULL DEFAULT FALSE AFTER sends_audio,
  ADD COLUMN camera_on BOOLEAN NOT NULL DEFAULT FALSE AFTER mic_on;

-- Điều khoản giám sát thêm câu "người trong phòng thấy bạn đang bật hay tắt camera". Cuộc họp chưa bắt đầu có dùng
-- camera phải đồng ý lại (BR-MEET-05); cuộc họp LIVE, PAUSED giữ điều khoản đã khóa.
UPDATE meetings SET terms_version = terms_version + 1 WHERE status = 'SCHEDULED' AND camera_enabled = TRUE;
