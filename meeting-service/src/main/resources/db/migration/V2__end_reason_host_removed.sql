-- NEN-MEET-01: thêm lý do kết thúc HOST_REMOVED (chủ trì rời nhóm khi cuộc họp đang diễn ra).
-- CHECK của end_reason trong V1 không đặt tên, MySQL tự đặt meetings_chk_N theo thứ tự khai báo.
-- Tìm tên đó trong information_schema thay vì đoán số; không tìm thấy thì PREPARE lỗi và migration dừng.
SET @end_reason_check := (
  SELECT cc.CONSTRAINT_NAME
  FROM information_schema.CHECK_CONSTRAINTS cc
  JOIN information_schema.TABLE_CONSTRAINTS tc
    ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
  WHERE cc.CONSTRAINT_SCHEMA = DATABASE()
    AND tc.TABLE_NAME = 'meetings'
    AND tc.CONSTRAINT_TYPE = 'CHECK'
    AND cc.CHECK_CLAUSE LIKE '%MAX_DURATION%');

SET @drop_end_reason_check := CONCAT('ALTER TABLE meetings DROP CHECK `', @end_reason_check, '`');
PREPARE drop_end_reason_check FROM @drop_end_reason_check;
EXECUTE drop_end_reason_check;
DEALLOCATE PREPARE drop_end_reason_check;

ALTER TABLE meetings ADD CONSTRAINT chk_meetings_end_reason
  CHECK (end_reason IS NULL OR end_reason IN ('HOST_ENDED','MAX_DURATION','IMPORTED','HOST_REMOVED'));
