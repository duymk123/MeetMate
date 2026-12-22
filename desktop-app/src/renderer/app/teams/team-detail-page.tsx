import { useQuery } from '@tanstack/react-query'
import { CalendarPlus, FileAudio, Settings, UserPlus } from 'lucide-react'
import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { TeamTranscriptSearch } from '@/app/transcripts/search'
import { PageHeader } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
import { InvitationPanel } from '@/components/features/teams/invitation-panel'
import { LeaveTeamButton } from '@/components/features/teams/leave-team-button'
import { TeamMeetings } from '@/components/features/teams/team-meetings'
import { TeamMembersPanel } from '@/components/features/teams/team-members-panel'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { teamsApi } from '@/lib/api/teams'
import { managesTeam, TEAM_ROLE_LABELS } from '@/lib/teams/roles'

/** SCR-06 Chi tiết nhóm: cuộc họp, tìm phiên âm, thành viên, lời mời. */
export function TeamDetailPage() {
  const { teamId = '' } = useParams()
  const [invitingTeam, setInvitingTeam] = useState<string | null>(null)
  const query = useQuery({ queryKey: ['teams', teamId], queryFn: () => teamsApi.detail(teamId) })
  if (query.isPending) return <Skeleton aria-label="Đang tải nhóm" className="h-48" />
  if (query.isError) return <LoadError error={query.error} onRetry={() => void query.refetch()} />
  const team = query.data
  const manager = managesTeam(team.myRole)
  const inviting = invitingTeam === teamId
  const path = '/teams/' + encodeURIComponent(teamId)
  return (
    <section className="space-y-8">
      <PageHeader title={team.name} back={{ to: '/teams', label: 'Danh sách nhóm' }}
        description={<>
          {team.description && <p className="text-foreground">{team.description}</p>}
          <p>{team.memberCount}/{team.memberLimit} thành viên, múi giờ {team.timezone}</p>
          <p>Vai trò của bạn: {TEAM_ROLE_LABELS[team.myRole]}</p>
        </>}
        actions={<>
          <Button asChild variant="ghost"><Link to={path + '/settings'}><Settings aria-hidden />Cài đặt nhóm</Link></Button>
          <Button asChild variant="outline"><Link to={path + '/import'}><FileAudio aria-hidden />Nhập file ghi âm</Link></Button>
          <Button asChild><Link to={'/meetings/new?team=' + encodeURIComponent(teamId)}><CalendarPlus aria-hidden />Tạo cuộc họp</Link></Button>
        </>} />
      <div className="grid items-start gap-8 lg:grid-cols-[minmax(0,1fr)_22rem]">
        <div className="min-w-0 space-y-8">
          <TeamMeetings key={'meetings-' + teamId} teamId={teamId} />
          <TeamTranscriptSearch key={'search-' + teamId} teamId={teamId} />
        </div>
        <div className="space-y-5">
          <TeamMembersPanel key={teamId} team={team} />
          {manager && <>
            {team.memberCount === 1 && <p className="text-sm text-muted-foreground">Mời thành viên để bắt đầu làm việc cùng nhóm.</p>}
            <Button variant="outline" className="w-full" aria-expanded={inviting} onClick={() => setInvitingTeam(inviting ? null : teamId)}>
              <UserPlus aria-hidden />{inviting ? 'Đóng lời mời' : 'Mời thành viên'}
            </Button>
            {inviting && <InvitationPanel key={teamId} teamId={teamId} />}
          </>}
          <LeaveTeamButton key={'leave-' + teamId} team={team} />
        </div>
      </div>
    </section>
  )
}
