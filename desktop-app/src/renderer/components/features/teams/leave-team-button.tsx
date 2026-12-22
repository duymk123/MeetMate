import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { useAction } from '@/hooks/use-api'
import { teamMembers } from '@/lib/api/team-members'
import { OWNER_LEAVE_HINT, type TeamDetail } from '@/lib/api/teams'
import { confirmer } from '@/lib/confirmer'

/** UC-TEAM-05 ở SCR-06: thành viên tự rời nhóm, xong thì về SCR-05. */
export function LeaveTeamButton({ team }: { team: TeamDetail }) {
  const client = useQueryClient()
  const navigate = useNavigate()
  const { busy, run } = useAction()
  const [hint, setHint] = useState('')

  async function leave() {
    // Trưởng nhóm phải chuyển quyền trước (E1). Server vẫn kiểm lại.
    if (team.myRole === 'OWNER') {
      setHint(OWNER_LEAVE_HINT)
      return
    }
    const question = 'Bạn sẽ mất quyền xem dữ liệu của nhóm ngay, kể cả các cuộc họp cũ đã tham gia. '
      + 'Các việc đang giao cho bạn và chưa hoàn thành sẽ không còn người phụ trách.'
    if (!await confirmer.ask(question,
      { title: `Rời nhóm ${team.name}?`, confirmLabel: 'Rời nhóm', destructive: true })) return
    await run(() => teamMembers(team.teamId).leave(), () => {
      void client.invalidateQueries({ queryKey: ['teams', 'mine'] })
      toast.success(`Bạn đã rời nhóm ${team.name}.`)
      // Bỏ cache của nhóm sau khi SCR-06 đóng, để màn hình này không tải lại nhóm đã rời.
      void Promise.resolve(navigate('/teams', { replace: true }))
        .then(() => client.removeQueries({ queryKey: ['teams', team.teamId] }))
    })
  }

  return (
    <div className="space-y-2">
      <Button variant="outline" disabled={busy} onClick={leave}>Rời nhóm</Button>
      {hint && <p role="status">{hint}</p>}
    </div>
  )
}
