import { useQuery } from '@tanstack/react-query'
import { useParams } from 'react-router'
import { PageHeader } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
import { FocusPolicyForm } from '@/components/features/teams/focus-policy-form'
import { TeamAiSettingsForm } from '@/components/features/teams/team-ai-settings-form'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { teamsApi } from '@/lib/api/teams'
import { managesTeam } from '@/lib/teams/roles'

/** SCR-07 Cài đặt nhóm: tab "Giám sát" (UC-TEAM-06) và "AI và lưu trữ" (UC-TEAM-07). */
export function TeamSettingsPage() {
  const { teamId = '' } = useParams()
  const team = useQuery({ queryKey: ['teams', teamId], queryFn: () => teamsApi.detail(teamId) })
  return (
    <section className="max-w-4xl space-y-6">
      <PageHeader title={team.data ? 'Cài đặt ' + team.data.name : 'Cài đặt nhóm'} back={{ to: '/teams/' + encodeURIComponent(teamId), label: 'Quay lại nhóm' }}
        description={team.isSuccess && !managesTeam(team.data.myRole) && <p>Chỉ trưởng nhóm và phó nhóm được đổi cài đặt. Bạn đang xem ở chế độ chỉ đọc.</p>} />
      {team.isPending && <Skeleton aria-label="Đang tải nhóm" className="h-24" />}
      {team.isError && <LoadError error={team.error} onRetry={() => void team.refetch()} />}
      {team.isSuccess && <>
        <Tabs defaultValue="focus">
          <TabsList>
            <TabsTrigger value="focus">Giám sát</TabsTrigger>
            <TabsTrigger value="ai">AI và lưu trữ</TabsTrigger>
          </TabsList>
          <TabsContent value="focus" className="rounded-lg border bg-card p-6">
            <FocusPolicyForm key={teamId} team={team.data} />
          </TabsContent>
          <TabsContent value="ai" className="rounded-lg border bg-card p-6">
            <TeamAiSettingsForm key={teamId} team={team.data} />
          </TabsContent>
        </Tabs>
      </>}
    </section>
  )
}
