import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { useNavigate, useParams } from 'react-router'
import { FileAudio, Upload } from 'lucide-react'
import type { RecordingFile } from '@shared/ipc'
import { PageHeader } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { useAction, useSession } from '@/hooks/use-api'
import { fileBridge } from '@/lib/desktop'
import { teamMembers } from '@/lib/api/team-members'
import { importMeeting, pendingUpload, uploadKey, uploadRecording, type Recording } from '@/lib/api/recordings'
import { importSchema, type ImportValues } from '@/schemas/forms'

export function ImportPage() {
  const { teamId = '' } = useParams()
  const { user } = useSession()
  if (!user) return null
  return <ImportForm key={teamId + user.userId} teamId={teamId} userId={user.userId} />
}

function ImportForm({ teamId, userId }: { teamId: string; userId: string }) {
  const navigate = useNavigate()
  const key = uploadKey(userId, teamId)
  const [pending, setPending] = useState(() => pendingUpload(key))
  const [file, setFile] = useState<RecordingFile>()
  const [ready, setReady] = useState<Recording>()
  const [percent, setPercent] = useState(0)
  const controller = useRef<AbortController | null>(null)
  useEffect(() => () => controller.current?.abort(), [])
  const { busy, run } = useAction()
  const members = useQuery({ queryKey: ['teams', teamId, 'members'], queryFn: teamMembers(teamId).list })
  const { register, handleSubmit, setValue, getValues, formState: { errors } } = useForm<ImportValues>({
    resolver: zodResolver(importSchema), defaultValues: { participantIds: [], consentConfirmed: false },
  })
  const resume = pending && pending.name === file?.name && pending.sizeBytes === file.sizeBytes

  function pick() {
    void run(async () => {
      const result = await fileBridge().pickRecording()
      if (!result.ok) throw new Error('Hãy chọn file MP3, WAV, M4A hoặc WebM tối đa 500 MB.')
      if (result.value) {
        setReady(undefined)
        setFile(result.value)
        setPercent(0)
        setValue('consentConfirmed', false)
      }
    })
  }

  const submit = (values: ImportValues) => run(async () => {
    if (!file) throw new Error('Hãy chọn file ghi âm.')
    const request = new AbortController()
    controller.current = request
    const { signal } = request
    try {
      const recording = ready ?? await uploadRecording(teamId, file, key, signal, setPercent)
      signal.throwIfAborted()
      setReady(recording)
      const meeting = await importMeeting(teamId, recording, values, signal)
      if (!signal.aborted) void navigate('/meetings/' + encodeURIComponent(meeting.meetingId))
    } catch (error) {
      if (!signal.aborted) throw error
    } finally {
      setPending(pendingUpload(key))
      controller.current = null
    }
  })

  return <section className="mx-auto max-w-3xl space-y-6">
    <PageHeader title="Nhập file ghi âm" back={{ to: '/teams/' + encodeURIComponent(teamId), label: 'Về nhóm' }}
      description="Cuộc họp đã ghi sẵn bằng công cụ khác. AI phiên âm, tạo biên bản và tìm công việc như họp trên MeetMate." />
    <form className="space-y-5 rounded-lg border bg-card p-6" onSubmit={event => void handleSubmit(submit)(event)}>
      <fieldset disabled={busy} className="space-y-4">
        <div className="space-y-2 rounded-md border border-dashed border-input p-5">
          <div className="flex items-center gap-2">
            <FileAudio aria-hidden className="size-5 shrink-0" />
            <span className="break-all">{file ? file.name + ' (' + (file.sizeBytes / 1048576).toFixed(2) + ' MB)' : 'MP3, WAV, M4A hoặc WebM'}</span>
          </div>
          <p className="text-sm text-muted-foreground">Tối đa 500 MB và 4 giờ. Phiên tải có hiệu lực 24 giờ.</p>
          {pending && !resume && <p role="status" className="break-all text-sm">
            Chọn lại {pending.name} để tải tiếp. Tải file khác sẽ bắt đầu phiên mới.
          </p>}
          <Button type="button" variant="outline" onClick={pick}>{file ? 'Chọn lại file' : 'Chọn file ghi âm'}</Button>
        </div>
        <Label htmlFor="title">Tiêu đề cuộc họp</Label>
        <Input id="title" maxLength={200} {...register('title')} />
        <Label htmlFor="occurredAt">Thời gian bắt đầu</Label>
        <Input id="occurredAt" type="datetime-local" {...register('occurredAt')} />
        <Label htmlFor="agenda">Chương trình họp (tùy chọn)</Label>
        <Textarea id="agenda" placeholder="Mỗi dòng một mục" {...register('agenda')} />
        <fieldset className="max-h-48 space-y-2 overflow-auto">
          <legend className="text-sm font-medium">Người tham gia (tùy chọn)</legend>
          <p className="text-sm text-muted-foreground">Bạn là chủ trì. Chọn thêm thành viên trong nhóm.</p>
          {members.isError && <Button type="button" variant="outline" onClick={() => void members.refetch()}>Tải lại thành viên</Button>}
          {members.data?.filter(m => m.userId !== userId).map(m => <label className="flex items-center gap-2.5 text-sm" key={m.userId}>
            <input type="checkbox" className="size-4 accent-primary" onChange={e => {
              const ids = getValues('participantIds')
              setValue('participantIds', e.target.checked ? [...ids, m.userId] : ids.filter(id => id !== m.userId))
            }} />{m.displayName}
          </label>)}
        </fieldset>
        <label className="flex items-start gap-2.5 text-sm">
          <input type="checkbox" className="mt-0.5 size-4 accent-primary" {...register('consentConfirmed')} />
          Tôi đã được những người trong file ghi âm đồng ý cho xử lý
        </label>
      </fieldset>
      {Object.entries(errors).map(([field, error]) => <p className="text-sm text-destructive" role="alert" key={field}>{error.message}</p>)}
      {busy && file && <div role="status" className="space-y-1">
        <p>{ready ? 'Đang tạo cuộc họp…' : percent === 100 ? 'Đang kiểm tra âm thanh…' : 'Đang tải lên ' + percent + '%'}</p>
        <progress aria-label="Tiến độ tải lên" className="h-2 w-full accent-primary" max={100} value={percent} />
      </div>}
      <div className="flex gap-2">
        <Button type="submit" disabled={busy || !file}><Upload aria-hidden />{ready ? 'Tạo cuộc họp' : resume ? 'Tiếp tục tải lên' : 'Tải lên'}</Button>
        {busy && !ready && file && <Button type="button" variant="outline" onClick={() => controller.current?.abort()}>Tạm dừng</Button>}
      </div>
    </form>
  </section>
}
