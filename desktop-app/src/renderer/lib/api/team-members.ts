import { teamRequest, type TeamDetail, type TeamRole } from './teams'

export type TeamMember = {
  userId: string
  displayName: string
  fullName?: string
  avatarUrl?: string | null
  role: TeamRole
  joinedAt: string
}

export function teamMembers(teamId: string) {
  const group = '/' + encodeURIComponent(teamId)
  return {
    list: () => teamRequest<TeamMember[]>(group + '/members'),
    remove: (userId: string) => teamRequest<void>(group + '/members/' + encodeURIComponent(userId), { method: 'DELETE' }),
    /** UC-TEAM-04 A2: chỉ trưởng nhóm; không nhận OWNER. */
    changeRole: (userId: string, role: Exclude<TeamRole, 'OWNER'>) =>
      teamRequest<void>(group + '/members/' + encodeURIComponent(userId) + '/role', {
        method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ role }),
      }),
    transfer: (newOwnerId: string) => teamRequest<TeamDetail>(group + '/ownership-transfer', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ newOwnerId }),
    }),
    /** UC-TEAM-05: chỉ MEMBER; OWNER nhận 409 OWNER_CANNOT_LEAVE. */
    leave: () => teamRequest<void>(group + '/leave', { method: 'POST' }),
  }
}
