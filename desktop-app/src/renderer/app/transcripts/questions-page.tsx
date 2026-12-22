import { useQuery } from '@tanstack/react-query'
import { ArrowLeft } from 'lucide-react'
import { Link, useParams } from 'react-router'
import { MeetingQuestions } from '@/components/features/meeting/meeting-questions'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { reviewApi } from '@/lib/api/transcripts'

export function QuestionsPage() {
  const { meetingId = '' } = useParams()
  const meeting = useQuery({
    queryKey: ['question-meeting', meetingId],
    queryFn: ({ signal }) => reviewApi.meeting(meetingId, signal),
    retry: false, gcTime: 0,
  })
  return <section className="mx-auto max-w-3xl space-y-5">
    <Link className="inline-flex items-center gap-2 text-sm underline" to={'/meetings/' + encodeURIComponent(meetingId)}>
      <ArrowLeft aria-hidden className="size-4" />Về cuộc họp
    </Link>
    <header className="space-y-1">
      <h1 className="text-2xl font-semibold">Hỏi đáp về cuộc họp</h1>
      <p className="text-muted-foreground">{meeting.data?.title}</p>
    </header>
    {meeting.isPending && <Skeleton className="h-40" aria-label="Đang tải cuộc họp" />}
    {meeting.isError && <div role="alert">{meeting.error.message} <Button onClick={() => void meeting.refetch()}>Thử lại</Button></div>}
    {meeting.isSuccess && (meeting.data.status === 'ENDED'
      ? <MeetingQuestions key={meetingId} meetingId={meetingId} />
      : <p role="status">Bạn có thể đặt câu hỏi khi cuộc họp kết thúc.</p>)}
  </section>
}
