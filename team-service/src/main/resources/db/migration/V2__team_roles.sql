-- UC-TEAM-04 A2: thêm vai trò phó nhóm (DEPUTY) và thư ký (SECRETARY).
-- CHECK của role trong V1 không đặt tên, MySQL tự đặt team_members_chk_N theo thứ tự khai báo.
-- Tìm tên đó trong information_schema thay vì đoán số; không tìm thấy thì PREPARE lỗi và migration dừng.
SET @role_check := (
  SELECT cc.CONSTRAINT_NAME
  FROM information_schema.CHECK_CONSTRAINTS cc
  JOIN information_schema.TABLE_CONSTRAINTS tc
    ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
  WHERE cc.CONSTRAINT_SCHEMA = DATABASE()
    AND tc.TABLE_NAME = 'team_members'
    AND tc.CONSTRAINT_TYPE = 'CHECK'
    AND cc.CHECK_CLAUSE LIKE '%OWNER%');

SET @drop_role_check := CONCAT('ALTER TABLE team_members DROP CHECK `', @role_check, '`');
PREPARE drop_role_check FROM @drop_role_check;
EXECUTE drop_role_check;
DEALLOCATE PREPARE drop_role_check;

ALTER TABLE team_members ADD CONSTRAINT chk_team_members_role
  CHECK (role IN ('OWNER','DEPUTY','SECRETARY','MEMBER'));
