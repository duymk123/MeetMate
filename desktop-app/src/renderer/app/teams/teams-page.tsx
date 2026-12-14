import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { CreateTeamForm } from '@/components/features/teams/create-team-form'
import { JoinTeamPanel } from '@/components/features/teams/join-team-panel'
import { teamsApi, type TeamDetail } from '@/lib/api/teams'

export function TeamsPage() {
  const [creating, setCreating] = useState(false)
  const navigate = useNavigate()
  const client = useQueryClient()
  const groups = useQuery({ queryKey: ['teams', 'mine'], queryFn: teamsApi.list })
  function openTeam(team: TeamDetail) {
    client.setQueryData(['teams', team.teamId], team)
    void client.invalidateQueries({ queryKey: ['teams', 'mine'] })
    void navigate('/teams/' + team.teamId)
  }
  return (
    <section className="max-w-3xl space-y-5">
      <header className="flex items-center justify-between gap-3">
        <h1 className="text-2xl font-semibold">Danh sách nhóm</h1>
        {!creating && <Button onClick={() => setCreating(true)}>Tạo nhóm</Button>}
      </header>
      {creating && <CreateTeamForm onCreated={openTeam} onCancel={() => setCreating(false)} />}
      {groups.isPending && <Skeleton className="h-20" aria-label="Đang tải danh sách nhóm" />}
      {groups.isError && <div role="alert">{groups.error.message} <Button onClick={() => groups.refetch()}>Thử lại</Button></div>}
      {groups.data?.length === 0 && <p>Bạn chưa tham gia nhóm nào.</p>}
      {groups.data && groups.data.length > 0 && (
        <ul className="divide-y rounded-lg border">
          {groups.data.map(team => <li key={team.teamId}>
            <Link className="flex items-center justify-between gap-4 p-4 hover:bg-muted" to={'/teams/' + team.teamId}>
              <strong>{team.name}</strong>
              <span>{team.myRole === 'OWNER' ? 'Trưởng nhóm' : 'Thành viên'} · {team.memberCount} thành viên</span>
            </Link>
          </li>)}
        </ul>
      )}
      <JoinTeamPanel onJoined={openTeam} />
    </section>
  )
}
