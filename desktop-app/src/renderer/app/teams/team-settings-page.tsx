import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { FocusPolicyForm } from '@/components/features/teams/focus-policy-form'
import { TeamAiSettingsForm } from '@/components/features/teams/team-ai-settings-form'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { teamsApi } from '@/lib/api/teams'

/** SCR-07 Cài đặt nhóm: tab "Giám sát" (UC-TEAM-06) và "AI và lưu trữ" (UC-TEAM-07). */
export function TeamSettingsPage() {
  const { teamId = '' } = useParams()
  const team = useQuery({ queryKey: ['teams', teamId], queryFn: () => teamsApi.detail(teamId) })
  return (
    <section className="max-w-3xl space-y-4">
      <Link to={'/teams/' + encodeURIComponent(teamId)} className="text-sm underline">Quay lại nhóm</Link>
      {team.isPending && <Skeleton aria-label="Đang tải nhóm" className="h-24" />}
      {team.isError && <div role="alert">{team.error.message} <Button onClick={() => team.refetch()}>Thử lại</Button></div>}
      {team.isSuccess && <>
        <h1 className="text-2xl font-semibold">Cài đặt nhóm {team.data.name}</h1>
        {team.data.myRole !== 'OWNER' && <p>Chỉ trưởng nhóm được đổi cài đặt. Bạn đang xem ở chế độ chỉ đọc.</p>}
        <Tabs defaultValue="focus">
          <TabsList>
            <TabsTrigger value="focus">Giám sát</TabsTrigger>
            <TabsTrigger value="ai">AI và lưu trữ</TabsTrigger>
          </TabsList>
          <TabsContent value="focus">
            <FocusPolicyForm key={teamId} team={team.data} />
          </TabsContent>
          <TabsContent value="ai">
            <TeamAiSettingsForm key={teamId} team={team.data} />
          </TabsContent>
        </Tabs>
      </>}
    </section>
  )
}
