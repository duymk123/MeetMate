-- Dữ liệu demo, chỉ chạy với profile demo: bản sao email và tên của các tài khoản demo.
-- Tài khoản demo nằm sẵn trong realm nên không có user.registered để dựng user_directory.
INSERT IGNORE INTO user_directory (user_id, email, display_name, synced_at) VALUES
  ('99999999-9999-4999-8999-999999999999', 'admin@meetmate.local', 'Admin', UTC_TIMESTAMP(6)),
  ('11111111-1111-4111-8111-111111111111', 'lan@meetmate.local', 'Lan', UTC_TIMESTAMP(6)),
  ('22222222-2222-4222-8222-222222222222', 'minh@meetmate.local', 'Minh', UTC_TIMESTAMP(6)),
  ('33333333-3333-4333-8333-333333333333', 'ha@meetmate.local', 'Hà', UTC_TIMESTAMP(6));

-- Tài khoản của 4 thành viên nhóm MeetMate.
INSERT IGNORE INTO user_directory (user_id, email, display_name, synced_at) VALUES
  ('d0000000-0000-4000-8000-000000000001', 'duy@meetmate.vn', 'Duy', UTC_TIMESTAMP(6)),
  ('d0000000-0000-4000-8000-000000000002', 'minh@meetmate.vn', 'Minh', UTC_TIMESTAMP(6)),
  ('d0000000-0000-4000-8000-000000000003', 'truong@meetmate.vn', 'Trường', UTC_TIMESTAMP(6)),
  ('d0000000-0000-4000-8000-000000000004', 'nam@meetmate.vn', 'Nam', UTC_TIMESTAMP(6));
