import { useQuery } from '@tanstack/react-query'
import { AudioLines, CalendarDays, ListChecks, Users, UsersRound, type LucideIcon } from 'lucide-react'
import { useState, type ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { getAdminStats, periods, type Stats, type StatsPeriod, type StatsResource } from '@/lib/api/admin-stats'

const number = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 })
const percent = new Intl.NumberFormat('vi-VN', { style: 'percent', maximumFractionDigits: 1 })
const statuses = [
  ['SCHEDULED', 'Đã lên lịch'], ['LIVE', 'Đang họp'], ['PAUSED', 'Tạm dừng'],
  ['ENDED', 'Đã kết thúc'], ['CANCELLED', 'Đã hủy'],
] as const
const reasons = [
  ['INSUFFICIENT_CONTENT', 'Không đủ nội dung'],
  ['LLM_UNAVAILABLE', 'Không kết nối được LLM'],
  ['LLM_MODE_UNAVAILABLE', 'Chế độ LLM không khả dụng'],
  ['TRANSCRIPTION_FAILED', 'Phiên âm thất bại'],
  ['EXTRACTION_FAILED', 'Trích xuất công việc thất bại'],
] as const

function Panel<K extends StatsResource>({ resource, period, title, icon: Icon, children }: {
  resource: K
  period: StatsPeriod
  title: string
  icon: LucideIcon
  children: (data: Stats<K>) => ReactNode
}) {
  const query = useQuery({
    queryKey: ['admin', 'stats', resource, period],
    queryFn: ({ signal }) => getAdminStats(resource, period, signal),
    retry: false,
  })
  return (
    <section aria-label={title} className="space-y-3 rounded-xl border bg-card p-4 text-card-foreground shadow-sm">
      <h3 className="flex items-center gap-2 font-semibold">
        <Icon aria-hidden="true" className="size-4 text-primary" />{title}
      </h3>
      {query.isPending ? <Skeleton className="h-24" role="status" aria-label={'Đang tải ' + title} /> :
        query.isError ? <div className="flex flex-wrap items-center justify-between gap-2">
          <span role="alert" className="text-sm text-muted-foreground">Không tải được</span>
          <Button size="sm" variant="outline" disabled={query.isFetching}
            onClick={() => void query.refetch()}>Thử lại</Button>
        </div> : children(query.data)}
    </section>
  )
}

function Metric({ value, label }: { value: number; label: string }) {
  return <p className="flex flex-wrap items-baseline gap-x-2">
    <strong className="text-2xl font-semibold">{number.format(value)}</strong>
    <span className="text-sm text-muted-foreground">{label}</span>
  </p>
}

function Row({ label, value }: { label: string; value: number | string }) {
  return <div className="flex justify-between gap-3 text-sm">
    <dt className="text-muted-foreground">{label}</dt>
    <dd className="font-medium">{typeof value === 'number' ? number.format(value) : value}</dd>
  </div>
}

function Meetings({ data }: { data: Stats<'meetings'> }) {
  const total = statuses.reduce((sum, [status]) => sum + data.byStatus[status], 0)
  return <>
    <Metric value={total} label="cuộc họp tạo trong kỳ" />
    <dl className="space-y-2">
      {statuses.map(([status, label]) => (
        <div key={status} className="grid grid-cols-[6rem_1fr_auto] items-center gap-3 text-sm">
          <dt className="text-muted-foreground">{label}</dt>
          <dd className="col-span-2 flex items-center gap-3">
            <div aria-hidden="true" className="h-2 flex-1 overflow-hidden rounded-full bg-muted">
              <div className="h-full rounded-full bg-primary"
                style={{ width: total ? (100 * data.byStatus[status] / total) + '%' : '0%' }} />
            </div>
            <span className="min-w-6 text-right font-medium">{number.format(data.byStatus[status])}</span>
          </dd>
        </div>
      ))}
    </dl>
    <dl className="space-y-2 border-t pt-3">
      <Row label="Cuộc họp kết thúc trong kỳ" value={data.meetingsHeld} />
      <Row label="Tổng thời lượng họp (phút)" value={data.totalMinutes} />
      <Row label="Biên bản phát hành" value={data.minutesPublished} />
    </dl>
  </>
}

function AiUsage({ data }: { data: Stats<'ai'> }) {
  const known = reasons.reduce((sum, [code]) => sum + (data.failuresByReason?.[code] ?? 0), 0)
  return <>
    <Metric value={data.audioHoursTranscribed} label="giờ âm thanh đã phiên âm" />
    <dl className="space-y-2">
      <Row label="Lượt xử lý thành công" value={data.jobsCompleted} />
      <Row label="Lượt xử lý thất bại" value={data.jobsFailed} />
      {data.jobsByLlmMode && <>
        <Row label="Lượt dùng LLM bên ngoài" value={data.jobsByLlmMode.EXTERNAL_API ?? 0} />
        <Row label="Lượt dùng LLM nội bộ" value={data.jobsByLlmMode.INTERNAL ?? 0} />
      </>}
    </dl>
    <div className="space-y-2 border-t pt-3">
      <h4 className="text-sm font-medium">Lý do thất bại</h4>
      {data.jobsFailed === 0 ? <p className="text-sm text-muted-foreground">Không có lỗi trong kỳ.</p> :
        <dl className="space-y-2">
          {reasons.map(([code, label]) => {
            const value = data.failuresByReason?.[code] ?? 0
            return value > 0 && <Row key={code} label={label} value={value} />
          })}
          {data.jobsFailed > known && <Row label="Lý do khác" value={data.jobsFailed - known} />}
        </dl>}
    </div>
  </>
}

export function UsageStats() {
  const [period, setPeriod] = useState<StatsPeriod>('30d')
  return <div className="space-y-4 py-3 tabular-nums">
    <header className="flex flex-wrap items-center justify-between gap-3">
      <h2 className="text-lg font-semibold">Thống kê sử dụng</h2>
      <div role="group" aria-label="Khoảng thời gian" className="flex gap-1 rounded-lg bg-muted p-1">
        {periods.map(key => <Button key={key} size="sm" aria-pressed={period === key}
          variant={period === key ? 'default' : 'ghost'} onClick={() => setPeriod(key)}>
          {key.slice(0, -1)} ngày
        </Button>)}
      </div>
    </header>
    <div className="grid gap-4 md:grid-cols-3">
      <Panel period={period} resource="users" title="Người dùng" icon={Users}>{data => <>
        <Metric value={data.newUsers} label="người dùng mới" />
        <dl className="space-y-2">
          <Row label="Tổng tài khoản" value={data.totalUsers} />
          <Row label="Đang bị khóa" value={data.disabledUsers} />
        </dl>
      </>}</Panel>
      <Panel period={period} resource="teams" title="Nhóm" icon={UsersRound}>{data => <>
        <Metric value={data.totalTeams} label="nhóm hiện có" />
        <dl className="space-y-2">
          <Row label="Nhóm mới" value={data.newTeams} />
          <Row label="Thành viên trung bình" value={data.averageMembers} />
        </dl>
      </>}</Panel>
      <Panel period={period} resource="tasks" title="Công việc" icon={ListChecks}>{data => <>
        <Metric value={data.tasksCreated} label="việc đã tạo" />
        <dl className="space-y-2">
          <Row label="Từ gợi ý AI" value={data.tasksFromAi} />
          <Row label="Tỉ lệ hoàn thành" value={percent.format(data.completionRate)} />
        </dl>
      </>}</Panel>
    </div>
    <div className="grid gap-4 md:grid-cols-2">
      <Panel period={period} resource="meetings" title="Cuộc họp" icon={CalendarDays}>
        {data => <Meetings data={data} />}
      </Panel>
      <Panel period={period} resource="ai" title="Xử lý AI" icon={AudioLines}>
        {data => <AiUsage data={data} />}
      </Panel>
    </div>
  </div>
}
