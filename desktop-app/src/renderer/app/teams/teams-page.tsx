import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Plus, Users } from 'lucide-react'
import { Avatar } from '@/components/features/shell/avatar'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { CreateTeamForm } from '@/components/features/teams/create-team-form'
import { JoinTeamPanel } from '@/components/features/teams/join-team-panel'
import { TEAM_ROLE_LABELS } from '@/lib/teams/roles'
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
    <section className="space-y-6">
      <PageHeader title="Danh sách nhóm" description="Mỗi nhóm có thành viên, cuộc họp và công việc riêng."
        actions={!creating && <Button onClick={() => setCreating(true)}><Plus aria-hidden />Tạo nhóm</Button>} />
      <div className="grid items-start gap-8 lg:grid-cols-[minmax(0,1fr)_22rem]">
      <div className="space-y-5">
      {creating && <CreateTeamForm onCreated={openTeam} onCancel={() => setCreating(false)} />}
      {groups.isPending && <Skeleton className="h-20" aria-label="Đang tải danh sách nhóm" />}
      {groups.isError && <LoadError error={groups.error} onRetry={() => void groups.refetch()} />}
      {groups.data?.length === 0 && <EmptyState icon={Users} title="Bạn chưa tham gia nhóm nào.">
        <p>Tạo nhóm mới rồi mời mọi người, hoặc nhập mã mời mà trưởng nhóm gửi cho bạn.</p>
      </EmptyState>}
      {groups.data && groups.data.length > 0 && (
        <ul className="divide-y overflow-hidden rounded-lg border bg-card">
          {groups.data.map(team => <li key={team.teamId}>
            <Link className="flex items-center gap-4 px-5 py-4 hover:bg-accent" to={'/teams/' + team.teamId}>
              <Avatar name={team.name} className="size-10 rounded-md text-sm" />
              <span className="min-w-0 flex-1"><strong className="block truncate font-semibold">{team.name}</strong>
                <span className="text-sm text-muted-foreground">{team.memberCount} thành viên</span></span>
              <span className="text-sm text-muted-foreground">{TEAM_ROLE_LABELS[team.myRole]}</span>
            </Link>
          </li>)}
        </ul>
      )}
      </div>
      <JoinTeamPanel onJoined={openTeam} />
      </div>
    </section>
  )
}
