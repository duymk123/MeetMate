import { useQuery } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { teamsApi } from '@/lib/api/teams'
import { Skeleton } from '@/components/ui/skeleton'
import { Button } from '@/components/ui/button'

export function TeamDetailPage() {
  const { teamId = '' } = useParams()
  const query = useQuery({ queryKey: ['teams', teamId], queryFn: () => teamsApi.detail(teamId) })
  return (
    <section className="max-w-2xl space-y-4">
      <Link to="/teams" className="text-sm underline">Danh sách nhóm</Link>
      {query.isPending && <Skeleton aria-label="Đang tải nhóm" className="h-24" />}
      {query.isError && <div role="alert">{query.error.message} <Button onClick={() => query.refetch()}>Thử lại</Button></div>}
      {query.data && <>
        <h1 className="text-2xl font-semibold">{query.data.name}</h1>
        {query.data.description && <p>{query.data.description}</p>}
        <p>{query.data.memberCount}/{query.data.memberLimit} thành viên · {query.data.timezone}</p>
        <p>Vai trò của bạn: {query.data.myRole === 'OWNER' ? 'Trưởng nhóm' : 'Thành viên'}</p>
        {query.data.myRole === 'OWNER' && query.data.memberCount === 1 && <p>Mời thành viên để bắt đầu làm việc cùng nhóm.</p>}
      </>}
    </section>
  )
}
