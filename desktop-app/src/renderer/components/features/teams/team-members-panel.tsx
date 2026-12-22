import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Avatar } from '@/components/features/shell/avatar'
import { Button } from '@/components/ui/button'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { teamMembers, type TeamMember } from '@/lib/api/team-members'
import type { TeamDetail } from '@/lib/api/teams'
import { confirmer } from '@/lib/confirmer'
import { cn } from 'cn'
import { ASSIGNABLE_ROLES, canRemove, TEAM_ROLE_LABELS, type AssignableRole } from '@/lib/teams/roles'

export function TeamMembersPanel({ team }: { team: TeamDetail }) {
  const api = teamMembers(team.teamId)
  const client = useQueryClient()
  const detailKey = ['teams', team.teamId]
  const membersKey = [...detailKey, 'members']
  const list = useQuery({ queryKey: membersKey, queryFn: api.list })
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const pending = useRef(false)

  async function manage(member: TeamMember, action: 'remove' | 'transfer') {
    if (pending.current) return
    const [description, title, confirmLabel] = action === 'remove'
      ? ['Người này sẽ mất quyền xem dữ liệu nhóm. Các việc đang giao cho họ và chưa hoàn thành sẽ không còn người phụ trách.',
        `Xóa ${member.displayName} khỏi nhóm?`, 'Xóa khỏi nhóm']
      : ['Bạn sẽ trở thành thành viên và mất quyền quản lý nhóm.',
        `Chuyển quyền trưởng nhóm cho ${member.displayName}?`, 'Chuyển quyền']
    if (!await confirmer.ask(description, { title, confirmLabel, destructive: true })) return
    await save(async () => {
      if (action === 'remove') {
        await api.remove(member.userId)
        return `Đã xóa ${member.displayName} khỏi nhóm.`
      }
      const updated = await api.transfer(member.userId)
      client.setQueryData(detailKey, updated)
      return `Đã chuyển quyền trưởng nhóm cho ${member.displayName}.`
    })
  }

  function changeRole(member: TeamMember, role: AssignableRole) {
    void save(async () => {
      await api.changeRole(member.userId, role)
      return `${member.displayName} giờ là ${TEAM_ROLE_LABELS[role].toLowerCase()}.`
    })
  }

  async function save(action: () => Promise<string>) {
    if (pending.current) return
    pending.current = true
    setBusy(true)
    setNotice('')
    setError('')
    try {
      setNotice(await action())
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Không thể cập nhật thành viên.')
    } finally {
      await Promise.all([
        client.invalidateQueries({ queryKey: detailKey, exact: true }),
        client.invalidateQueries({ queryKey: membersKey }),
        client.invalidateQueries({ queryKey: ['teams', 'mine'] }),
      ])
      pending.current = false
      setBusy(false)
    }
  }

  return (
    <section aria-labelledby="team-members-heading" className="space-y-3 rounded-lg border bg-card p-5">
      <h2 id="team-members-heading" className="font-semibold">Thành viên nhóm</h2>
      {list.isPending && <Skeleton className="h-16" aria-label="Đang tải thành viên" />}
      {list.isError && <p role="alert">{list.error.message} <Button onClick={() => list.refetch()}>Tải lại thành viên</Button></p>}
      {list.isSuccess && (list.data.length === 0 ? <p>Danh sách thành viên trống.</p> :
        <ul className="divide-y">{list.data.map(member => (
          <li key={member.userId} className="flex flex-wrap items-center justify-between gap-x-3 gap-y-2 py-3 first:pt-1 last:pb-0">
            <Avatar name={member.displayName} url={member.avatarUrl} className="size-9" />
            <div className="min-w-0 flex-1 text-sm">
              <strong>{member.displayName}</strong>
              {member.fullName && member.fullName !== member.displayName && <span className="text-muted-foreground"> ({member.fullName})</span>}
              <p className="text-sm text-muted-foreground">
                {TEAM_ROLE_LABELS[member.role]}, tham gia {new Date(member.joinedAt).toLocaleDateString('vi-VN', { timeZone: team.timezone })}
              </p>
            </div>
            {canRemove(team.myRole, member.role) && <div className={cn('flex items-center', team.myRole === 'OWNER' && 'w-full flex-wrap')}>
              {team.myRole === 'OWNER' && <>
                <Select className="mr-1 h-8 w-32" value={member.role} disabled={busy} aria-label={'Vai trò của ' + member.displayName}
                  onChange={event => changeRole(member, event.target.value as AssignableRole)}>
                  {ASSIGNABLE_ROLES.map(role => <option key={role} value={role}>{TEAM_ROLE_LABELS[role]}</option>)}
                </Select>
                <Button variant="ghost" size="sm" className="px-2" disabled={busy} onClick={() => manage(member, 'transfer')}
                  aria-label={'Chuyển quyền trưởng nhóm cho ' + member.displayName}>Chuyển quyền</Button>
              </>}
              <Button variant="ghost" size="sm" className="px-2 text-destructive hover:text-destructive" disabled={busy} onClick={() => manage(member, 'remove')}
                aria-label={'Xóa ' + member.displayName + ' khỏi nhóm'}>Xóa</Button>
            </div>}
          </li>
        ))}</ul>)}
      {team.myRole === 'OWNER' && list.data && list.data.length > 1 && <p className="text-sm text-muted-foreground">
        Phó nhóm mời người, xóa thành viên, đổi cài đặt nhóm. Phó nhóm và thư ký quản lý mọi công việc của nhóm.
      </p>}
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
