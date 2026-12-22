import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { TeamTranscriptSearch } from '@/app/transcripts/search'
import { InvitationPanel } from '@/components/features/teams/invitation-panel'
import { LeaveTeamButton } from '@/components/features/teams/leave-team-button'
import { TeamMembersPanel } from '@/components/features/teams/team-members-panel'
import { Link, useParams } from 'react-router'
import { teamsApi } from '@/lib/api/teams'
import { Skeleton } from '@/components/ui/skeleton'
import { Button } from '@/components/ui/button'

export function TeamDetailPage() {
  const { teamId = '' } = useParams()
  const [invitingTeam, setInvitingTeam] = useState<string | null>(null)
  const query = useQuery({ queryKey: ['teams', teamId], queryFn: () => teamsApi.detail(teamId) })
  return (
    <section className="max-w-2xl space-y-4">
      <Link to="/teams" className="text-sm underline">Danh sách nhóm</Link>
      {query.isPending && <Skeleton aria-label="Đang tải nhóm" className="h-24" />}
      {query.isError && <div role="alert">{query.error.message} <Button onClick={() => query.refetch()}>Thử lại</Button></div>}
      {query.isSuccess && <>
        <h1 className="text-2xl font-semibold">{query.data.name}</h1>
        {query.data.description && <p>{query.data.description}</p>}
        <p>{query.data.memberCount}/{query.data.memberLimit} thành viên · {query.data.timezone}</p>
        <p>Vai trò của bạn: {query.data.myRole === 'OWNER' ? 'Trưởng nhóm' : 'Thành viên'}</p>
        <Link to={'/teams/' + encodeURIComponent(teamId) + '/settings'} className="text-sm underline">Cài đặt nhóm</Link>
        <Link to={'/teams/' + encodeURIComponent(teamId) + '/import'} className="ml-4 text-sm underline">Nhập file ghi âm</Link>
        <TeamTranscriptSearch key={'search-' + teamId} teamId={teamId} />
        <TeamMembersPanel key={teamId} team={query.data} />
        {query.data.myRole === 'OWNER' && query.data.memberCount === 1 && <p>Mời thành viên để bắt đầu làm việc cùng nhóm.</p>}
        {query.data.myRole === 'OWNER' && <>
          <Button aria-expanded={invitingTeam === teamId} onClick={() => setInvitingTeam(invitingTeam === teamId ? null : teamId)}>
            {invitingTeam === teamId ? 'Đóng lời mời' : 'Mời thành viên'}
          </Button>
          {invitingTeam === teamId && <InvitationPanel key={teamId} teamId={teamId} />}
        </>}
        <LeaveTeamButton key={'leave-' + teamId} team={query.data} />
      </>}
    </section>
  )
}
