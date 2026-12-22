import type { TeamRole } from '@/lib/api/teams'

/** Tên và quyền của từng vai trò trong nhóm (BR-TEAM-04, BR-TEAM-07). Chỉ để ẩn hiện nút; service luôn kiểm lại (P6). */
export const TEAM_ROLE_LABELS: Record<TeamRole, string> = {
  OWNER: 'Trưởng nhóm',
  DEPUTY: 'Phó nhóm',
  SECRETARY: 'Thư ký',
  MEMBER: 'Thành viên',
}

/** Vai trò trưởng nhóm gán được. Đổi trưởng nhóm thì dùng "Chuyển quyền". */
export const ASSIGNABLE_ROLES = ['DEPUTY', 'SECRETARY', 'MEMBER'] as const
export type AssignableRole = (typeof ASSIGNABLE_ROLES)[number]

/** Mời người, xóa thành viên, đổi cài đặt nhóm. */
export const managesTeam = (role?: TeamRole) => role === 'OWNER' || role === 'DEPUTY'

/** Duyệt, giao, sửa, hủy mọi việc của nhóm. */
export const managesTasks = (role?: TeamRole) => managesTeam(role) || role === 'SECRETARY'

/** Phó nhóm chỉ xóa được thư ký và thành viên. */
export const canRemove = (mine: TeamRole, theirs: TeamRole) =>
  theirs !== 'OWNER' && (mine === 'OWNER' || (mine === 'DEPUTY' && theirs !== 'DEPUTY'))
