import { teamRequest } from './teams'

export type FocusLevel = 'LIGHT' | 'MEDIUM' | 'STRICT'
export type LlmMode = 'EXTERNAL_API' | 'INTERNAL'

/** BR-TEAM-06: cài đặt nhóm chỉ áp dụng cho cuộc họp tạo sau lúc lưu. */
export const SAVED_FOR_NEW_MEETINGS = 'Đã lưu. Thay đổi chỉ áp dụng cho cuộc họp tạo sau này.'

/** TeamFocusPolicy của team-service (UC-TEAM-06). appExceptions là khóa trong danh mục của focus-service. */
export type TeamFocusPolicy = {
  focusEnabledByDefault: boolean
  cameraAllowed: boolean
  defaultLevel: FocusLevel
  appExceptions: string[]
  version: number
}

/** TeamSettings của team-service (UC-TEAM-07). minutesRetentionDays null hoặc không có nghĩa là không tự xóa (C13). */
export type TeamSettings = {
  llmMode: LlmMode
  transcriptRetentionDays: number
  minutesRetentionDays?: number | null
  version: number
}

/** UpdateTeamSettingsRequest: minutesRetentionDays bắt buộc có mặt, null là không tự xóa. */
export type UpdateTeamSettings = Required<TeamSettings> & { minutesRetentionDays: number | null }

/** Cài đặt nhóm ở SCR-07. Xem: thành viên nhóm. Sửa: trưởng nhóm, gửi kèm version đang xem. */
export function teamSettings(teamId: string) {
  const group = '/' + encodeURIComponent(teamId)
  const json = { 'Content-Type': 'application/json' }
  return {
    focusPolicy: () => teamRequest<TeamFocusPolicy>(group + '/focus-policy'),
    saveFocusPolicy: (body: TeamFocusPolicy) => teamRequest<TeamFocusPolicy>(group + '/focus-policy', {
      method: 'PUT', headers: json, body: JSON.stringify(body),
    }),
    settings: () => teamRequest<TeamSettings>(group + '/settings'),
    saveSettings: (body: UpdateTeamSettings) => teamRequest<TeamSettings>(group + '/settings', {
      method: 'PUT', headers: json, body: JSON.stringify(body),
    }),
  }
}
