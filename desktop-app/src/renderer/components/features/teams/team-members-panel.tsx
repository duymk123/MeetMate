import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Avatar } from '@/components/features/shell/avatar'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { teamMembers, type TeamMember } from '@/lib/api/team-members'
import type { TeamDetail } from '@/lib/api/teams'
import { confirmer } from '@/lib/confirmer'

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
    pending.current = true
    setBusy(true)
    setNotice('')
    setError('')
    try {
      if (action === 'remove') {
        await api.remove(member.userId)
        setNotice(`Đã xóa ${member.displayName} khỏi nhóm.`)
      } else {
        const updated = await api.transfer(member.userId)
        client.setQueryData(detailKey, updated)
        setNotice(`Đã chuyển quyền trưởng nhóm cho ${member.displayName}.`)
      }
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
                {member.role === 'OWNER' ? 'Trưởng nhóm' : 'Thành viên'}, tham gia {new Date(member.joinedAt).toLocaleDateString('vi-VN', { timeZone: team.timezone })}
              </p>
            </div>
            {team.myRole === 'OWNER' && member.role === 'MEMBER' && <div className="-mt-1 flex w-full flex-wrap pl-9">
              <Button variant="ghost" size="sm" disabled={busy} onClick={() => manage(member, 'transfer')}
                aria-label={'Chuyển quyền trưởng nhóm cho ' + member.displayName}>Chuyển quyền</Button>
              <Button variant="ghost" size="sm" className="text-destructive hover:text-destructive" disabled={busy} onClick={() => manage(member, 'remove')}
                aria-label={'Xóa ' + member.displayName + ' khỏi nhóm'}>Xóa</Button>
            </div>}
          </li>
        ))}</ul>)}
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
