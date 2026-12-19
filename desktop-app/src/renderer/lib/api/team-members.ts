import { teamRequest, type TeamDetail } from './teams'

export type TeamMember = {
  userId: string
  displayName: string
  fullName?: string
  avatarUrl?: string | null
  role: 'OWNER' | 'MEMBER'
  joinedAt: string
}

export function teamMembers(teamId: string) {
  const group = '/' + encodeURIComponent(teamId)
  return {
    list: () => teamRequest<TeamMember[]>(group + '/members'),
    remove: (userId: string) => teamRequest<void>(group + '/members/' + encodeURIComponent(userId), { method: 'DELETE' }),
    transfer: (newOwnerId: string) => teamRequest<TeamDetail>(group + '/ownership-transfer', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ newOwnerId }),
    }),
    /** UC-TEAM-05: chỉ MEMBER; OWNER nhận 409 OWNER_CANNOT_LEAVE. */
    leave: () => teamRequest<void>(group + '/leave', { method: 'POST' }),
  }
}
