import { zodResolver } from '@hookform/resolvers/zod'
import { Clock3, Send } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link } from 'react-router'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Textarea } from '@/components/ui/textarea'
import { useAction } from '@/hooks/use-api'
import { askQuestion, type Answer } from '@/lib/api/questions'
import { formatOffset } from '@/lib/format'
import { questionSchema, type QuestionValues } from '@/schemas/forms'

export function MeetingQuestions({ meetingId }: { meetingId: string }) {
  // Dữ liệu hỏi đáp chỉ ở trong màn hình hiện tại, không đưa vào query cache hay URL.
  const [result, setResult] = useState<Answer>()
  const { register, handleSubmit, setError, clearErrors, formState: { errors } } = useForm<QuestionValues>({
    resolver: zodResolver(questionSchema), defaultValues: { question: '' },
  })
  const { busy, run } = useAction()
  const active = useRef<AbortController | null>(null)
  useEffect(() => () => active.current?.abort(), [])

  const submit = ({ question }: QuestionValues) => run(async () => {
    const request = new AbortController()
    active.current = request
    setResult(undefined)
    try {
      const data = await askQuestion(meetingId, question, request.signal)
      if (!request.signal.aborted) setResult(data)
    } catch (error) {
      if (!request.signal.aborted) {
        setError('root', { message: error instanceof Error ? error.message : 'Chưa gửi được câu hỏi.' })
      }
    } finally {
      active.current = null
    }
  })

  return <div className="space-y-5">
    <form className="space-y-3 rounded-lg border bg-card p-5" onSubmit={event => void handleSubmit(submit)(event)}>
      <Label htmlFor="meeting-question">Câu hỏi của bạn</Label>
      <Textarea id="meeting-question" rows={3} className="min-h-24" readOnly={busy}
        autoComplete="off" aria-describedby="question-help" aria-invalid={!!errors.question}
        placeholder="Ví dụ, nhóm đã chốt ngày demo nào?"
        {...register('question', { onChange: () => {
          setResult(undefined)
          clearErrors('root')
        } })} />
      <p className="text-sm text-muted-foreground" id="question-help">
        Nhập 5–500 ký tự. MeetMate chỉ dùng bản phiên âm của cuộc họp này và không lưu nội dung hỏi đáp.
      </p>
      {errors.question && <p role="alert" className="text-sm text-destructive">{errors.question.message}</p>}
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <span className="text-sm text-muted-foreground">Tối đa 20 câu mỗi ngày cho cuộc họp này.</span>
        <Button type="submit" disabled={busy}><Send aria-hidden />{busy ? 'Đang tìm câu trả lời…' : 'Gửi câu hỏi'}</Button>
      </div>
    </form>
    <div aria-live="polite">
      {result && <article className="space-y-4 rounded-lg border bg-card p-5 text-card-foreground">
        <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
          <span className="rounded-md bg-secondary px-2 py-1 font-medium text-secondary-foreground">Do AI tạo</span>
          <span className="text-muted-foreground">Hôm nay còn {result.remainingToday}/20 lượt hỏi</span>
        </div>
        <p className="whitespace-pre-wrap break-words leading-relaxed">{result.answer}</p>
        {result.found && <div className="space-y-2 border-t pt-4">
          <h2 className="text-sm font-semibold">Nguồn trong bản phiên âm</h2>
          <ul className="flex flex-wrap gap-2">
            {result.sources.map(source => <li key={source.segmentId}>
              <Link className="inline-flex items-center gap-2 rounded-md border px-3 py-2 text-sm hover:bg-accent"
                to={'/meetings/' + encodeURIComponent(meetingId) + '?segmentId=' + encodeURIComponent(source.segmentId)}>
                <Clock3 aria-hidden className="size-4" />
                <span className="tabular-nums">{formatOffset(source.startMs)}</span>
                {source.speakerName}
              </Link>
            </li>)}
          </ul>
        </div>}
      </article>}
    </div>
  </div>
}
