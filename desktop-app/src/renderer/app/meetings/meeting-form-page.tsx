import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Users } from 'lucide-react'
import { useRef, useState } from 'react'
import { Link, Navigate, useNavigate, useParams, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { MeetingForm } from '@/components/features/meeting/meeting-form'
import { Field } from '@/components/features/shell/field'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction, useSession } from '@/hooks/use-api'
import { ApiError } from '@/lib/api/errors'
import { meetingKeys, meetingsApi, type MeetingDetail, type MeetingInput } from '@/lib/api/meetings'
import { teamMembers } from '@/lib/api/team-members'
import { teamSettings } from '@/lib/api/team-settings'
import { teamsApi } from '@/lib/api/teams'
import { toLocalInput } from '@/lib/format'
import type { MeetingValues } from '@/schemas/forms'

/** Thành viên và chính sách giám sát của nhóm, để điền sẵn form (UC-MEET-01 bước 1). */
function useTeamDefaults(teamId: string) {
  const members = useQuery({
    queryKey: ['teams', teamId, 'members'], queryFn: teamMembers(teamId).list, enabled: !!teamId,
  })
  const policy = useQuery({
    queryKey: ['teams', teamId, 'focus-policy'], queryFn: teamSettings(teamId).focusPolicy, enabled: !!teamId,
  })
  return { members, policy }
}

function nextHour(): string {
  const date = new Date(Date.now() + 60 * 60_000)
  date.setMinutes(0, 0, 0)
  return toLocalInput(date)
}

/** SCR-09 Tạo cuộc họp (UC-MEET-01). */
export function CreateMeetingPage() {
  const [params, setParams] = useSearchParams()
  const teams = useQuery({ queryKey: ['teams', 'mine'], queryFn: teamsApi.list })
  const teamId = params.get('team') || teams.data?.[0]?.teamId || ''
  // Đổi nhóm giữa chừng thì giữ phần đã nhập.
  const [typed, setTyped] = useState<Partial<MeetingValues>>({})
  return (
    <section className="mx-auto max-w-4xl space-y-6">
      <PageHeader title="Tạo cuộc họp" back={{ to: '/meetings', label: 'Cuộc họp' }} />
      {teams.isPending && <Skeleton className="h-64" aria-label="Đang tải nhóm" />}
      {teams.isError && <LoadError error={teams.error} onRetry={() => void teams.refetch()} />}
      {teams.data?.length === 0 && <EmptyState icon={Users} title="Bạn chưa ở trong nhóm nào">
        <p>Cuộc họp luôn thuộc về một nhóm. Tạo nhóm hoặc vào nhóm bằng mã mời trước.</p>
        <Button asChild><Link to="/teams">Mở danh sách nhóm</Link></Button>
      </EmptyState>}
      {!!teams.data?.length && <>
        <div className="max-w-sm">
          <Field id="meeting-team" label="Nhóm">
            <Select id="meeting-team" value={teamId} onChange={(event) => setParams({ team: event.target.value }, { replace: true })}>
              {teams.data.map((team) => <option key={team.teamId} value={team.teamId}>{team.name}</option>)}
            </Select>
          </Field>
        </div>
        <CreateForm key={teamId} teamId={teamId} typed={typed} onValuesChange={setTyped} />
      </>}
    </section>
  )
}

function CreateForm({ teamId, typed, onValuesChange }: {
  teamId: string; typed: Partial<MeetingValues>; onValuesChange(values: MeetingValues): void
}) {
  const navigate = useNavigate()
  const client = useQueryClient()
  const userId = useSession().user?.userId
  const { busy, run } = useAction()
  const attempt = useRef<{ payload: string; key: string } | null>(null)
  const [kept] = useState(typed)
  const [start] = useState(nextHour)
  const { members, policy } = useTeamDefaults(teamId)
  if (members.isPending || policy.isPending) return <Skeleton className="h-96" aria-label="Đang tải thành viên nhóm" />
  const failed = members.isError ? members : policy.isError ? policy : null
  if (failed?.error) return <LoadError error={failed.error} onRetry={() => void failed.refetch()} />
  const others = (members.data ?? []).filter((member) => member.userId !== userId)
  const defaults = policy.data!

  const submit = (input: MeetingInput, now: boolean) => run(async () => {
    // Gửi lặp do mạng thì dùng lại khóa (E5); đổi nội dung thì khóa mới.
    const { externalMeetingUrl, ...rest } = input
    const body: MeetingInput = externalMeetingUrl ? { ...rest, externalMeetingUrl } : rest
    const payload = JSON.stringify({ body, now })
    if (attempt.current?.payload !== payload) attempt.current = { payload, key: crypto.randomUUID() }
    const meeting = await meetingsApi.create(teamId, body, attempt.current.key)
    client.setQueryData(meetingKeys.detail(meeting.meetingId), meeting)
    void client.invalidateQueries({ queryKey: meetingKeys.all })
    toast.success(now ? 'Đã tạo cuộc họp.' : 'Đã lên lịch và gửi lời mời.')
    void navigate('/meetings/' + encodeURIComponent(meeting.meetingId) + (now ? '/lobby' : ''), { replace: true })
  })

  return <MeetingForm
    editing={false} busy={busy} members={others} cameraAllowed={defaults.cameraAllowed}
    defaults={{
      title: '', description: '', startAt: start, duration: 60, agenda: '', callMode: 'IN_APP', captureMode: 'PER_DEVICE', externalMeetingUrl: '',
      ...kept,
      // Người mời và giám sát luôn theo nhóm đang chọn.
      inviteeIds: others.map((member) => member.userId).slice(0, 50),
      focusEnabled: defaults.focusEnabledByDefault, focusLevel: defaults.defaultLevel,
      cameraEnabled: defaults.cameraAllowed && defaults.focusEnabledByDefault,
    }}
    onValuesChange={onValuesChange}
    onSubmit={(input, now) => void submit(input, now)}
    onCancel={() => void navigate('/meetings')}
  />
}

/** SCR-09 chế độ sửa (UC-MEET-02). */
export function EditMeetingPage() {
  const { meetingId = '' } = useParams()
  const meeting = useQuery({
    queryKey: meetingKeys.detail(meetingId), queryFn: ({ signal }) => meetingsApi.detail(meetingId, { signal }),
  })
  const path = '/meetings/' + encodeURIComponent(meetingId)
  if (meeting.isPending) return <Skeleton className="h-96" aria-label="Đang tải cuộc họp" />
  if (meeting.isError) return <LoadError error={meeting.error} onRetry={() => void meeting.refetch()} />
  if (meeting.data.status !== 'SCHEDULED' || meeting.data.myRole !== 'HOST') return <Navigate to={path} replace />
  return (
    <section className="mx-auto max-w-4xl space-y-6">
      <PageHeader title="Sửa cuộc họp" back={{ to: path, label: meeting.data.title }} />
      <EditForm key={meeting.data.version} meeting={meeting.data} path={path} />
    </section>
  )
}

function EditForm({ meeting, path }: { meeting: MeetingDetail; path: string }) {
  const navigate = useNavigate()
  const client = useQueryClient()
  const { busy, run } = useAction()
  const { members, policy } = useTeamDefaults(meeting.teamId)
  if (members.isPending || policy.isPending) return <Skeleton className="h-96" aria-label="Đang tải thành viên nhóm" />
  const failed = members.isError ? members : policy.isError ? policy : null
  if (failed?.error) return <LoadError error={failed.error} onRetry={() => void failed.refetch()} />
  const others = (members.data ?? []).filter((member) => member.userId !== meeting.host.userId)
  const memberIds = new Set(others.map((member) => member.userId))
  const defaults: MeetingValues = {
    title: meeting.title,
    description: meeting.description ?? '',
    startAt: meeting.scheduledStartAt ? toLocalInput(meeting.scheduledStartAt) : '',
    duration: meeting.expectedDurationMinutes ?? 60,
    agenda: (meeting.agenda ?? []).map((item) => item.title).join('\n'),
    inviteeIds: (meeting.invitees ?? []).filter((person) => person.status !== 'REMOVED' && memberIds.has(person.userId)).map((person) => person.userId),
    callMode: meeting.callMode ?? 'EXTERNAL',
    captureMode: meeting.captureMode === 'IMPORT' ? 'PER_DEVICE' : meeting.captureMode,
    focusEnabled: meeting.focusPolicy.enabled,
    focusLevel: meeting.focusPolicy.level,
    cameraEnabled: meeting.focusPolicy.cameraEnabled,
    externalMeetingUrl: meeting.externalMeetingUrl ?? '',
  }
  const submit = (input: MeetingInput) => run(async () => {
    // Giờ không đổi thì không gửi, để sửa được cuộc họp vừa qua giờ hẹn.
    const same = input.scheduledStartAt && toLocalInput(input.scheduledStartAt) === defaults.startAt
    try {
      const saved = await meetingsApi.update(meeting.meetingId, { ...input, scheduledStartAt: same ? undefined : input.scheduledStartAt }, meeting.version)
      client.setQueryData(meetingKeys.detail(meeting.meetingId), saved)
      void client.invalidateQueries({ queryKey: meetingKeys.all })
      toast.success('Đã lưu cuộc họp.')
      void navigate(path, { replace: true })
    } catch (error) {
      if (error instanceof ApiError && ['CONCURRENT_UPDATE', 'INVALID_STATE'].includes(error.code)) {
        void client.invalidateQueries({ queryKey: meetingKeys.detail(meeting.meetingId) })
      }
      throw error
    }
  })
  return <MeetingForm editing busy={busy} members={others} cameraAllowed={policy.data!.cameraAllowed} defaults={defaults}
    onSubmit={(input) => void submit(input)} onCancel={() => void navigate(path)} />
}
