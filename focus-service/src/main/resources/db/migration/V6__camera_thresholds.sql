-- V14 sửa ngày 2026-12-23: S2, S3 (camera) kéo dài 10 giây thì nhắc và ghi cảnh báo cùng lúc, ở cả ba mức. S1, S4 giữ
-- nguyên. Chính sách của cuộc họp đã bắt đầu nằm ở meeting_focus_policies nên không đổi.
UPDATE focus_settings
SET levels = JSON_SET(levels,
      '$.LIGHT.S2_ABSENT', JSON_OBJECT('nudgeAfterSeconds', 10, 'warnAfterSeconds', 0),
      '$.LIGHT.S3_NOT_LOOKING', JSON_OBJECT('nudgeAfterSeconds', 10, 'warnAfterSeconds', 0),
      '$.MEDIUM.S2_ABSENT', JSON_OBJECT('nudgeAfterSeconds', 10, 'warnAfterSeconds', 0),
      '$.MEDIUM.S3_NOT_LOOKING', JSON_OBJECT('nudgeAfterSeconds', 10, 'warnAfterSeconds', 0),
      '$.STRICT.S2_ABSENT', JSON_OBJECT('nudgeAfterSeconds', 10, 'warnAfterSeconds', 0),
      '$.STRICT.S3_NOT_LOOKING', JSON_OBJECT('nudgeAfterSeconds', 10, 'warnAfterSeconds', 0)),
    version = version + 1,
    updated_at = CURRENT_TIMESTAMP(6)
WHERE config_key = 'global';
