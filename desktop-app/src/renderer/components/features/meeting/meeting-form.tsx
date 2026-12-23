import { zodResolver } from '@hookform/resolvers/zod'
import { cn } from 'cn'
import { CalendarCheck, Zap } from 'lucide-react'
import type { FormEvent } from 'react'
import { useForm, useWatch, type UseFormRegisterReturn } from 'react-hook-form'
import { Avatar } from '@/components/features/shell/avatar'
import { Field } from '@/components/features/shell/field'
import { Panel } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Textarea } from '@/components/ui/textarea'
import type { CallMode, LiveCaptureMode, MeetingInput } from '@/lib/api/meetings'
import type { TeamMember } from '@/lib/api/team-members'
import { CALL_HINTS, CALL_LABELS, CAPTURE_HINTS, CAPTURE_LABELS, FOCUS_LEVEL_LABELS } from '@/lib/meeting/labels'
import { meetingSchema, nonEmptyLines, type MeetingValues } from '@/schemas/forms'

const PLACES: CallMode[] = ['IN_APP', 'EXTERNAL']
const MODES: LiveCaptureMode[] = ['PER_DEVICE', 'HOST_LOOPBACK', 'ROOM']
const DURATIONS = [15, 30, 45, 60, 90, 120, 180, 240]
const PAST_ALLOWANCE_MS = 5 * 60_000

function toInput(values: MeetingValues, now: boolean): MeetingInput {
  const inApp = values.callMode === 'IN_APP'
  return {
    title: values.title,
    description: values.description,
    scheduledStartAt: now ? undefined : new Date(values.startAt).toISOString(),
    expectedDurationMinutes: values.duration,
    agenda: nonEmptyLines(values.agenda),
    inviteeIds: values.inviteeIds,
    callMode: values.callMode,
    // Gọi trong MeetMate thì máy ai thu giọng người đó, không có link ngoài (BR-MEET-09).
    captureMode: inApp ? 'PER_DEVICE' : values.captureMode,
    focusPolicy: { enabled: values.focusEnabled, level: values.focusLevel, cameraEnabled: values.focusEnabled && values.cameraEnabled },
    externalMeetingUrl: (!inApp && values.externalMeetingUrl) || null,
  }
}

/**
 * Form của SCR-09 (UC-MEET-01, UC-MEET-02). `members` không gồm chủ trì. Đang sửa thì chỉ có nút "Lưu".
 */
export function MeetingForm({ defaults, members, cameraAllowed, editing, busy, onValuesChange, onSubmit, onCancel }: {
  defaults: MeetingValues
  members: TeamMember[]
  cameraAllowed: boolean
  editing: boolean
  busy: boolean
  onValuesChange?(values: MeetingValues): void
  onSubmit(input: MeetingInput, now: boolean): void
  onCancel(): void
}) {
  const { register, control, handleSubmit, setValue, setError, getValues, formState: { errors } } = useForm({
    resolver: zodResolver(meetingSchema), defaultValues: defaults,
  })
  const [place, mode, focusEnabled, invited] = useWatch({ control, name: ['callMode', 'captureMode', 'focusEnabled', 'inviteeIds'] })

  function send(values: MeetingValues, now: boolean) {
    if (!now) {
      const start = Date.parse(values.startAt)
      const unchanged = editing && values.startAt === defaults.startAt
      if (Number.isNaN(start)) return setError('startAt', { message: 'Chọn ngày giờ bắt đầu.' })
      if (!unchanged && start < Date.now() - PAST_ALLOWANCE_MS) return setError('startAt', { message: 'Giờ bắt đầu đã qua. Chọn giờ khác.' })
    }
    onSubmit(toInput(values, now), now)
  }
  function submit(event: FormEvent<HTMLFormElement>) {
    // Enter trong ô nhập dùng nút đầu tiên, là "Lên lịch".
    const button = (event.nativeEvent as SubmitEvent).submitter
    const now = button instanceof HTMLButtonElement && button.value === 'now'
    void handleSubmit((values) => send(values, now))(event)
  }
  const toggle = (id: string, checked: boolean) =>
    setValue('inviteeIds', checked ? [...invited, id] : invited.filter((item) => item !== id), { shouldValidate: true })

  return (
    <form className="space-y-5" noValidate onChange={() => onValuesChange?.(getValues() as MeetingValues)}
      onSubmit={submit}>
      <Panel title="Nội dung">
        <Field id="meeting-title" label="Tiêu đề" error={errors.title?.message}>
          <Input id="meeting-title" maxLength={200} aria-invalid={!!errors.title} placeholder="Ví dụ: Họp tuần 12, chốt bản demo" {...register('title')} />
        </Field>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field id="meeting-start" label="Bắt đầu lúc" error={errors.startAt?.message}
            hint={editing ? undefined : 'Không cần chọn nếu bạn bấm "Họp ngay".'}>
            <Input id="meeting-start" type="datetime-local" aria-invalid={!!errors.startAt} {...register('startAt')} />
          </Field>
          <Field id="meeting-duration" label="Dự kiến kéo dài" error={errors.duration?.message}>
            <Select id="meeting-duration" {...register('duration')}>
              {[...new Set([...DURATIONS, defaults.duration])].sort((a, b) => a - b).map((minutes) =>
                <option key={minutes} value={minutes}>{minutes < 60 ? minutes + ' phút' : minutes % 60 ? Math.floor(minutes / 60) + ' giờ ' + (minutes % 60) + ' phút' : minutes / 60 + ' giờ'}</option>)}
            </Select>
          </Field>
        </div>
        <Field id="meeting-agenda" label="Chương trình họp (tùy chọn)" error={errors.agenda?.message}
          hint="Mỗi dòng một mục. AI dựa vào đây để chia chủ đề trong biên bản.">
          <Textarea id="meeting-agenda" className="min-h-24" {...register('agenda')} />
        </Field>
        <Field id="meeting-description" label="Mô tả (tùy chọn)" error={errors.description?.message}>
          <Textarea id="meeting-description" maxLength={2000} {...register('description')} />
        </Field>
      </Panel>

      <Panel title="Họp ở đâu">
        <div role="radiogroup" aria-label="Họp ở đâu" className="grid gap-3 md:grid-cols-2">
          {PLACES.map((value) => <Choice key={value} value={value} checked={place === value} label={CALL_LABELS[value]} hint={CALL_HINTS[value]} field={register('callMode')} />)}
        </div>
        {place === 'EXTERNAL' && <Field id="meeting-url" label="Link họp Meet, Zoom, Teams (tùy chọn)" error={errors.externalMeetingUrl?.message}
          hint="Mọi người bấm link này để vào họp. Họp trực tiếp thì bỏ trống.">
          <Input id="meeting-url" type="url" placeholder="https://meet.google.com/…" aria-invalid={!!errors.externalMeetingUrl} {...register('externalMeetingUrl')} />
        </Field>}
      </Panel>

      <Panel title={`Người được mời (${invited.length}/${members.length})`} actions={members.length > 0 && <>
        <Button type="button" size="sm" variant="ghost" onClick={() => setValue('inviteeIds', members.map((member) => member.userId).slice(0, 50))}>Chọn tất cả</Button>
        <Button type="button" size="sm" variant="ghost" onClick={() => setValue('inviteeIds', [])}>Bỏ chọn</Button>
      </>}>
        {members.length === 0 ? <p className="text-sm text-muted-foreground">Nhóm chưa có thành viên nào khác. Bạn vẫn họp một mình được.</p> :
          <ul className="grid gap-1 sm:grid-cols-2">
            {members.map((member) => (
              <li key={member.userId}>
                <label className="flex cursor-pointer items-center gap-3 rounded-md px-2 py-1.5 hover:bg-accent">
                  <input type="checkbox" className="size-4 accent-primary" checked={invited.includes(member.userId)}
                    onChange={(event) => toggle(member.userId, event.target.checked)} />
                  <Avatar name={member.displayName} url={member.avatarUrl} />
                  <span className="truncate text-sm">{member.displayName}</span>
                </label>
              </li>
            ))}
          </ul>}
        {errors.inviteeIds && <p role="alert" className="text-sm text-destructive">{errors.inviteeIds.message}</p>}
      </Panel>

      {place === 'EXTERNAL' && <Panel title="Cách thu âm">
        <div role="radiogroup" aria-label="Cách thu âm" className="grid gap-3 md:grid-cols-3">
          {MODES.map((value) => <Choice key={value} value={value} checked={mode === value} label={CAPTURE_LABELS[value]} hint={CAPTURE_HINTS[value]} field={register('captureMode')} />)}
        </div>
      </Panel>}

      <Panel title="Giám sát tập trung">
        <label className="flex items-start gap-3">
          <input type="checkbox" className="mt-1 size-4 accent-primary" {...register('focusEnabled')} />
          <span>
            <span className="font-medium">Bật giám sát cho cuộc họp này</span>
            <span className="block text-sm text-muted-foreground">Nhắc riêng từng người khi mất tập trung. Trong lúc họp chủ trì chỉ thấy số người, không thấy tên.</span>
          </span>
        </label>
        {focusEnabled && (
          <div className="grid gap-4 border-t pt-4 sm:grid-cols-2">
            <Field id="meeting-level" label="Mức nhắc">
              <Select id="meeting-level" {...register('focusLevel')}>
                {(['LIGHT', 'MEDIUM', 'STRICT'] as const).map((level) => <option key={level} value={level}>{FOCUS_LEVEL_LABELS[level]}</option>)}
              </Select>
            </Field>
            <label className="flex items-start gap-3 sm:pt-6">
              <input type="checkbox" className="mt-1 size-4 accent-primary" disabled={!cameraAllowed} {...register('cameraEnabled')} />
              <span className={cameraAllowed ? '' : 'text-muted-foreground'}>
                Dùng camera để biết ai rời máy
                <span className="block text-sm text-muted-foreground">
                  {cameraAllowed ? 'Hình chỉ xử lý trên máy từng người, không gửi đi.' : 'Nhóm đang không cho phép dùng camera.'}
                </span>
              </span>
            </label>
          </div>
        )}
      </Panel>

      {editing && <p className="text-sm text-muted-foreground">Đổi nơi họp, cách thu âm hoặc giám sát thì mọi người phải đồng ý điều khoản lại.</p>}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={busy}><CalendarCheck aria-hidden />{editing ? 'Lưu' : 'Lên lịch'}</Button>
        {!editing && <Button type="submit" value="now" variant="outline" disabled={busy}><Zap aria-hidden />Họp ngay</Button>}
        <Button type="button" variant="ghost" disabled={busy} onClick={onCancel}>Hủy</Button>
      </div>
    </form>
  )
}

/** Một lựa chọn trong nhóm, có lời giải thích bên dưới. */
function Choice({ value, checked, label, hint, field }: { value: string; checked: boolean; label: string; hint: string; field: UseFormRegisterReturn }) {
  return (
    <label className={cn('cursor-pointer space-y-1.5 rounded-md border p-3.5 has-focus-visible:ring-[3px] has-focus-visible:ring-ring/50',
      checked ? 'border-primary bg-primary/5' : 'border-input hover:bg-accent/60')}>
      <span className="flex items-center gap-2 text-sm font-medium">
        <input type="radio" value={value} className="accent-primary" {...field} />{label}
      </span>
      <span className="block text-sm text-muted-foreground">{hint}</span>
    </label>
  )
}
