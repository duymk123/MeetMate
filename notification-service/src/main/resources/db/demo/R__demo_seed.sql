-- Dữ liệu demo, chỉ chạy với profile demo: bản sao email và tên của 4 tài khoản demo.
-- Tài khoản demo nằm sẵn trong realm nên không có user.registered để dựng user_directory.
INSERT IGNORE INTO user_directory (user_id, email, display_name, synced_at) VALUES
  ('99999999-9999-4999-8999-999999999999', 'admin@meetmate.local', 'Admin', UTC_TIMESTAMP(6)),
  ('11111111-1111-4111-8111-111111111111', 'lan@meetmate.local', 'Lan', UTC_TIMESTAMP(6)),
  ('22222222-2222-4222-8222-222222222222', 'minh@meetmate.local', 'Minh', UTC_TIMESTAMP(6)),
  ('33333333-3333-4333-8333-333333333333', 'ha@meetmate.local', 'Hà', UTC_TIMESTAMP(6));
