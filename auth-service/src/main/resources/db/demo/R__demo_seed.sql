-- Dữ liệu demo, chỉ chạy với profile demo (docs/local-development.md, mục "Tài khoản demo").
-- id bằng id cố định của user trong infrastructure/keycloak/meetmate-realm.json. Mật khẩu nằm ở Keycloak.
-- Chạy lại an toàn: INSERT IGNORE không ghi đè hồ sơ đã sửa.
INSERT IGNORE INTO user_profiles (id, email, full_name, display_name, status, created_at, updated_at, version) VALUES
  ('99999999-9999-4999-8999-999999999999', 'admin@meetmate.local', 'Quản trị MeetMate', 'Admin', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
  ('11111111-1111-4111-8111-111111111111', 'lan@meetmate.local', 'Nguyễn Thị Lan', 'Lan', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
  ('22222222-2222-4222-8222-222222222222', 'minh@meetmate.local', 'Trần Văn Minh', 'Minh', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
  ('33333333-3333-4333-8333-333333333333', 'ha@meetmate.local', 'Lê Thu Hà', 'Hà', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);

-- Tài khoản của 4 thành viên nhóm MeetMate.
INSERT IGNORE INTO user_profiles (id, email, full_name, display_name, status, created_at, updated_at, version) VALUES
  ('d0000000-0000-4000-8000-000000000001', 'duy@meetmate.vn', 'Phan Minh Duy', 'Duy', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
  ('d0000000-0000-4000-8000-000000000002', 'minh@meetmate.vn', 'Xa Bảo Minh', 'Minh', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
  ('d0000000-0000-4000-8000-000000000003', 'truong@meetmate.vn', 'Đoàn Nguyễn Trường', 'Trường', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0),
  ('d0000000-0000-4000-8000-000000000004', 'nam@meetmate.vn', 'Đỗ Trọng Nam', 'Nam', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);
