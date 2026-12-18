-- Giá trị khởi tạo của focus-service (docs/database/focus/README.md, docs/architecture/focus-engine.md).
-- Dòng global của focus_settings: ngưỡng theo mục "Ngưỡng theo mức (V14)" của focus-engine.md (MEDIUM theo V14,
-- LIGHT nhân đôi, STRICT giảm một nửa), hạn giải trình và hạn xử lý 7 ngày (C13), danh mục phiên bản 1.
INSERT INTO focus_settings (config_key, levels, dispute_window_days, review_window_days, catalog_version,
                            updated_by, created_at, updated_at)
VALUES ('global',
        '{"LIGHT":{"S1_OFF_MEETING_APP":{"nudgeAfterSeconds":120,"warnAfterSeconds":240},"S2_ABSENT":{"nudgeAfterSeconds":120,"warnAfterSeconds":240},"S3_NOT_LOOKING":{"nudgeAfterSeconds":120,"warnAfterSeconds":240},"S4_IDLE_SILENT":{"nudgeAfterSeconds":600,"warnAfterSeconds":600}},"MEDIUM":{"S1_OFF_MEETING_APP":{"nudgeAfterSeconds":60,"warnAfterSeconds":120},"S2_ABSENT":{"nudgeAfterSeconds":60,"warnAfterSeconds":120},"S3_NOT_LOOKING":{"nudgeAfterSeconds":60,"warnAfterSeconds":120},"S4_IDLE_SILENT":{"nudgeAfterSeconds":300,"warnAfterSeconds":300}},"STRICT":{"S1_OFF_MEETING_APP":{"nudgeAfterSeconds":30,"warnAfterSeconds":60},"S2_ABSENT":{"nudgeAfterSeconds":30,"warnAfterSeconds":60},"S3_NOT_LOOKING":{"nudgeAfterSeconds":30,"warnAfterSeconds":60},"S4_IDLE_SILENT":{"nudgeAfterSeconds":150,"warnAfterSeconds":150}}}',
        7, 7, 1, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6));

-- Danh mục seed đề xuất ở focus-engine.md, mục "Danh mục ứng dụng". Mục MEETING là mục hệ thống (BR-FOCUS-06).
-- Tên tiến trình là tên trên Windows, cần kiểm lại trên máy thật.
INSERT INTO app_catalog_items (item_key, display_name, category, process_names, window_title_keywords,
                               is_system, active, updated_by, created_at, updated_at)
VALUES
  ('zoom', 'Zoom', 'MEETING', JSON_ARRAY('Zoom.exe'), JSON_ARRAY(),
   TRUE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('teams', 'Microsoft Teams', 'MEETING', JSON_ARRAY('ms-teams.exe', 'Teams.exe'), JSON_ARRAY(),
   TRUE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('google-meet', 'Google Meet', 'MEETING', JSON_ARRAY(), JSON_ARRAY('Google Meet', 'Meet -'),
   TRUE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('vscode', 'Visual Studio Code', 'WORK', JSON_ARRAY('Code.exe'), JSON_ARRAY(),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('ms-word', 'Microsoft Word', 'WORK', JSON_ARRAY('WINWORD.EXE'), JSON_ARRAY(),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('ms-excel', 'Microsoft Excel', 'WORK', JSON_ARRAY('EXCEL.EXE'), JSON_ARRAY(),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('ms-powerpoint', 'Microsoft PowerPoint', 'WORK', JSON_ARRAY('POWERPNT.EXE'), JSON_ARRAY(),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('google-docs', 'Google Docs, Sheets, Slides', 'WORK', JSON_ARRAY(),
   JSON_ARRAY('Google Docs', 'Google Sheets', 'Google Slides'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('figma', 'Figma', 'WORK', JSON_ARRAY('Figma.exe'), JSON_ARRAY('Figma'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('youtube', 'YouTube', 'VIDEO', JSON_ARRAY(), JSON_ARRAY('YouTube'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('netflix', 'Netflix', 'VIDEO', JSON_ARRAY(), JSON_ARRAY('Netflix'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('facebook', 'Facebook', 'SOCIAL', JSON_ARRAY(), JSON_ARRAY('Facebook'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('tiktok', 'TikTok', 'SOCIAL', JSON_ARRAY(), JSON_ARRAY('TikTok'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('zalo', 'Zalo', 'SOCIAL', JSON_ARRAY('Zalo.exe'), JSON_ARRAY(),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('steam', 'Steam', 'GAME', JSON_ARRAY('steam.exe'), JSON_ARRAY(),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('league-of-legends', 'League of Legends', 'GAME', JSON_ARRAY('LeagueClient.exe', 'League of Legends.exe'),
   JSON_ARRAY(), FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6)),
  ('shopee', 'Shopee', 'OTHER', JSON_ARRAY(), JSON_ARRAY('Shopee'),
   FALSE, TRUE, NULL, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6));
