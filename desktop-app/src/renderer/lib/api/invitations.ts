import { teamRequest } from './teams'

export type Invitation = {
  invitationId: string
  email: string
  status: 'PENDING' | 'EXPIRED' | 'REVOKED' | 'ACCEPTED' | 'DECLINED'
  invitedBy: string
  createdAt: string
  expiresAt: string
}

export type InviteResult = {
  email: string
  outcome: 'INVITED' | 'ALREADY_MEMBER' | 'ALREADY_INVITED' | 'DUPLICATE'
  invitation?: Invitation
}

export type InviteCode = { code: string; expiresAt: string }

export function teamInvitations(teamId: string) {
  const group = '/' + encodeURIComponent(teamId)
  const list = group + '/invitations'
  const code = group + '/invite-code'
  return {
    list: () => teamRequest<Invitation[]>(list),
    invite: (emails: string[]) => teamRequest<{ results: InviteResult[] }>(list, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ emails }),
    }),
    revoke: (id: string) => teamRequest<void>(list + '/' + encodeURIComponent(id) + '/revoke', { method: 'POST' }),
    resend: (id: string) => teamRequest<Invitation>(list + '/' + encodeURIComponent(id) + '/resend', { method: 'POST' }),
    generate: () => teamRequest<InviteCode>(code, { method: 'POST' }),
    disable: () => teamRequest<void>(code, { method: 'DELETE' }),
  }
}
