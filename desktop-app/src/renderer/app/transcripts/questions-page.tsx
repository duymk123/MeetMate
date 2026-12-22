import { useQuery } from '@tanstack/react-query'
import { useParams } from 'react-router'
import { MeetingQuestions } from '@/components/features/meeting/meeting-questions'
import { PageHeader } from '@/components/features/shell/page-header'
import { LoadError } from '@/components/features/shell/states'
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
    <PageHeader title="Hỏi đáp về cuộc họp" back={{ to: '/meetings/' + encodeURIComponent(meetingId), label: 'Về cuộc họp' }}
      description={meeting.data?.title} />
    {meeting.isPending && <Skeleton className="h-40" aria-label="Đang tải cuộc họp" />}
    {meeting.isError && <LoadError error={meeting.error} onRetry={() => void meeting.refetch()} />}
    {meeting.isSuccess && (meeting.data.status === 'ENDED'
      ? <MeetingQuestions key={meetingId} meetingId={meetingId} />
      : <p role="status">Bạn có thể đặt câu hỏi khi cuộc họp kết thúc.</p>)}
  </section>
}
