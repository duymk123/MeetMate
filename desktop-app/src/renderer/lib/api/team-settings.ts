import { teamRequest } from './teams'

export type FocusLevel = 'LIGHT' | 'MEDIUM' | 'STRICT'

/** TeamFocusPolicy của team-service (UC-TEAM-06). appExceptions là khóa trong danh mục của focus-service. */
export type TeamFocusPolicy = {
  focusEnabledByDefault: boolean
  cameraAllowed: boolean
  defaultLevel: FocusLevel
  appExceptions: string[]
  version: number
}

/** Cài đặt nhóm ở SCR-07. Xem: thành viên nhóm. Sửa: trưởng nhóm, gửi kèm version đang xem. */
export function teamSettings(teamId: string) {
  const group = '/' + encodeURIComponent(teamId)
  const json = { 'Content-Type': 'application/json' }
  return {
    focusPolicy: () => teamRequest<TeamFocusPolicy>(group + '/focus-policy'),
    saveFocusPolicy: (body: TeamFocusPolicy) => teamRequest<TeamFocusPolicy>(group + '/focus-policy', {
      method: 'PUT', headers: json, body: JSON.stringify(body),
    }),
  }
}
