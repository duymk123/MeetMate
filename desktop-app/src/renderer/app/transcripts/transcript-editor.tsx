import { zodResolver } from '@hookform/resolvers/zod'
import { useState } from 'react'
import { useForm, useWatch } from 'react-hook-form'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { useAction } from '@/hooks/use-api'
import { ApiError } from '@/lib/api/errors'
import { reviewApi, type Participant, type ReviewSegment, type SpeakerLabel } from '@/lib/api/transcripts'
import { transcriptEditSchema, type TranscriptEditValues } from '@/schemas/forms'

export type EditTarget = ReviewSegment | SpeakerLabel

type Props = {
  meetingId: string
  target: EditTarget
  people: Participant[]
  cancel: () => void
  refresh: (saved: boolean) => Promise<void>
}

export function TranscriptEditor({ meetingId, target, people, cancel, refresh }: Props) {
  const line = 'segmentId' in target ? target : undefined
  const label = 'label' in target ? target : undefined
  const { busy, run } = useAction()
  const [conflict, setConflict] = useState(false)
  const { control, register, handleSubmit, formState: { errors }, setError } = useForm<TranscriptEditValues>({
    resolver: zodResolver(transcriptEditSchema),
    defaultValues: {
      text: line?.text,
      speaker: line ? 'keep' : label?.assignedUserId ?? (label?.guestName ? 'guest' : ''),
      guestName: label?.guestName ?? '',
    },
  })
  const speaker = useWatch({ control, name: 'speaker' })

  function save(values: TranscriptEditValues) {
    if (conflict) return
    const { speaker, guestName, text } = values
    const { version } = target
    if (line && text === line.text && speaker === 'keep') {
      setError('root', { message: 'Bạn chưa thay đổi nội dung hoặc người nói.' })
      return
    }
    void run(async () => {
      try {
        if (line) {
          const change = speaker === 'keep' ? {} : speaker === 'guest'
            ? { speakerGuestName: guestName } : { speakerUserId: speaker }
          await reviewApi.updateSegment(meetingId, line.segmentId, {
            version, ...change, ...(text === line.text ? {} : { text }),
          })
        } else if (label) {
          await reviewApi.assignSpeaker(meetingId, label.label, speaker === 'guest'
            ? { version, guestName } : { version, userId: speaker })
        }
      } catch (error) {
        if (error instanceof ApiError) {
          if (error.code === 'CONCURRENT_UPDATE') {
            setConflict(true)
            return
          }
          if (error.code === 'NOT_A_PARTICIPANT') setError('speaker', { message: error.message })
          if ([403, 404, 410].includes(error.status) || error.code === 'INVALID_STATE') await refresh(false)
        }
        throw error
      }
      toast.success(line ? 'Đã lưu đoạn phiên âm.' : 'Đã gán người nói.')
      await refresh(true)
    })
  }

  return <form onSubmit={handleSubmit(save)} aria-label={line ? 'Sửa đoạn phiên âm' : 'Gán người nói'}
    className="space-y-3 rounded-lg border bg-background p-4 text-sm">
    <fieldset disabled={busy} className="space-y-3">
      <legend className="font-semibold">{line ? 'Chỉ sửa đoạn này' : 'Gán cho toàn bộ nhãn ' + label?.label}</legend>
      {line && <label className="block space-y-1">
        <span>Nội dung phiên âm</span>
        <Textarea readOnly={conflict} {...register('text')} rows={3} aria-invalid={!!errors.text} />
      </label>}
      {errors.text && <p role="alert">{errors.text.message}</p>}
      <label className="block space-y-1">
        <span>Người nói</span>
        <select disabled={conflict} className="block h-9 w-full rounded-md border border-input bg-background px-3"
          {...register('speaker')} aria-invalid={!!errors.speaker}>
          {line ? <option value="keep">Giữ nguyên người nói</option> : <option value="">Chọn người nói</option>}
          {people.map(person => <option key={person.userId} value={person.userId}>{person.displayName}</option>)}
          <option value="guest">Nhập tên khách</option>
        </select>
      </label>
      {errors.speaker && <p role="alert">{errors.speaker.message}</p>}
      {speaker === 'guest' && <label className="block space-y-1">
        <span>Tên khách</span>
        <Input readOnly={conflict} {...register('guestName')} aria-invalid={!!errors.guestName} />
      </label>}
      {errors.guestName && <p role="alert">{errors.guestName.message}</p>}
      {errors.root && <p role="alert">{errors.root.message}</p>}
    </fieldset>
    {conflict && <p role="alert">Phiên âm vừa được sửa ở nơi khác. Hãy sao chép phần bạn muốn giữ trước khi tải lại.</p>}
    <div className="flex justify-end gap-2">
      <Button type="button" size="sm" variant="outline" disabled={busy} onClick={cancel}>Hủy</Button>
      {conflict ? <Button key="reload" type="button" size="sm" disabled={busy}
        onClick={() => void run(() => refresh(false))}>Tải lại phiên âm</Button>
        : <Button type="submit" size="sm" disabled={busy}>{busy ? 'Đang lưu…' : 'Lưu'}</Button>}
    </div>
  </form>
}
