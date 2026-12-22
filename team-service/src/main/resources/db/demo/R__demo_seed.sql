-- Dữ liệu demo, chỉ chạy với profile demo: "Nhóm demo" do Lan làm trưởng nhóm, Minh và Hà là thành viên.
-- Cài đặt nhóm mặc định: LLM EXTERNAL_API (C04), giám sát mức MEDIUM. Chạy lại an toàn (INSERT IGNORE).
INSERT IGNORE INTO teams (id, name, description, timezone, owner_id, created_by, created_at, updated_at, version) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', 'Nhóm demo', 'Nhóm có sẵn để thử cuộc họp khi dev', 'Asia/Ho_Chi_Minh',
   '11111111-1111-4111-8111-111111111111', '11111111-1111-4111-8111-111111111111', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);

INSERT IGNORE INTO team_members (id, team_id, user_id, role, joined_via, joined_at) VALUES
  ('a0000000-0000-4000-8000-000000000001', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', '11111111-1111-4111-8111-111111111111', 'OWNER', 'CREATOR', UTC_TIMESTAMP(6)),
  ('a0000000-0000-4000-8000-000000000002', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', '22222222-2222-4222-8222-222222222222', 'MEMBER', 'INVITE_CODE', UTC_TIMESTAMP(6)),
  ('a0000000-0000-4000-8000-000000000003', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', '33333333-3333-4333-8333-333333333333', 'MEMBER', 'INVITE_CODE', UTC_TIMESTAMP(6));

INSERT IGNORE INTO team_settings (team_id, llm_mode, transcript_retention_days, minutes_retention_days, updated_by, created_at, updated_at, version) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', 'EXTERNAL_API', 90, NULL, '11111111-1111-4111-8111-111111111111', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);

INSERT IGNORE INTO team_focus_policies (team_id, focus_enabled_by_default, camera_allowed, default_level, updated_by, created_at, updated_at, version) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa', TRUE, TRUE, 'MEDIUM', '11111111-1111-4111-8111-111111111111', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);

-- "Nhóm MeetMate": Duy làm trưởng nhóm; Minh, Trường, Nam là thành viên.
INSERT IGNORE INTO teams (id, name, description, timezone, owner_id, created_by, created_at, updated_at, version) VALUES
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'Nhóm MeetMate', 'Nhóm của 4 thành viên phát triển MeetMate', 'Asia/Ho_Chi_Minh',
   'd0000000-0000-4000-8000-000000000001', 'd0000000-0000-4000-8000-000000000001', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);

INSERT IGNORE INTO team_members (id, team_id, user_id, role, joined_via, joined_at) VALUES
  ('d1000000-0000-4000-8000-000000000001', 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'd0000000-0000-4000-8000-000000000001', 'OWNER', 'CREATOR', UTC_TIMESTAMP(6)),
  ('d1000000-0000-4000-8000-000000000002', 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'd0000000-0000-4000-8000-000000000002', 'MEMBER', 'INVITE_CODE', UTC_TIMESTAMP(6)),
  ('d1000000-0000-4000-8000-000000000003', 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'd0000000-0000-4000-8000-000000000003', 'MEMBER', 'INVITE_CODE', UTC_TIMESTAMP(6)),
  ('d1000000-0000-4000-8000-000000000004', 'dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'd0000000-0000-4000-8000-000000000004', 'MEMBER', 'INVITE_CODE', UTC_TIMESTAMP(6));

INSERT IGNORE INTO team_settings (team_id, llm_mode, transcript_retention_days, minutes_retention_days, updated_by, created_at, updated_at, version) VALUES
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd', 'EXTERNAL_API', 90, NULL, 'd0000000-0000-4000-8000-000000000001', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);

INSERT IGNORE INTO team_focus_policies (team_id, focus_enabled_by_default, camera_allowed, default_level, updated_by, created_at, updated_at, version) VALUES
  ('dddddddd-dddd-4ddd-8ddd-dddddddddddd', TRUE, TRUE, 'MEDIUM', 'd0000000-0000-4000-8000-000000000001', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 0);
