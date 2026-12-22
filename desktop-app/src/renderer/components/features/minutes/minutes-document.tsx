import { Quote } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import type { MinutesContent } from '@/lib/api/minutes'

/** Biểu tượng bằng chứng, mở phiên âm tại đoạn đó (UC-SUM-02 bước 3, E3). */
function Evidence({ meetingId, ids, available }: { meetingId: string; ids?: string[]; available: boolean }) {
  if (!ids?.length) return null
  return (
    <span className="ml-1.5 inline-flex gap-1 align-middle">
      {ids.map((id, index) => {
        const name = 'Xem bằng chứng ' + (index + 1) + ' trong phiên âm'
        return available ? (
          <Link key={id} to={'/meetings/' + encodeURIComponent(meetingId) + '?segmentId=' + encodeURIComponent(id)} aria-label={name} title={name}
            className="inline-flex size-5 items-center justify-center rounded bg-primary/10 text-primary hover:bg-primary hover:text-primary-foreground">
            <Quote className="size-3" aria-hidden />
          </Link>
        ) : (
          <span key={id} role="img" aria-label="Phiên âm đã hết thời gian lưu" title="Phiên âm đã hết thời gian lưu"
            className="inline-flex size-5 items-center justify-center rounded bg-muted text-muted-foreground opacity-60">
            <Quote className="size-3" aria-hidden />
          </span>
        )
      })}
    </span>
  )
}

function Part({ title, children }: { title: string; children: ReactNode }) {
  return <section className="space-y-3"><h2 className="text-lg font-semibold">{title}</h2>{children}</section>
}

/** Nội dung biên bản để đọc. `evidence`: `none` khi người xem không được mời nên không mở được phiên âm. */
export function MinutesDocument({ meetingId, content, evidence }: {
  meetingId: string; content: MinutesContent; evidence: 'links' | 'expired' | 'none'
}) {
  const source = (ids?: string[]) => evidence === 'none' ? null : <Evidence meetingId={meetingId} ids={ids} available={evidence === 'links'} />
  const empty = !content.overview && !content.topics.length && !content.decisions.length && !content.openIssues.length
  if (empty) return <p className="text-muted-foreground">Biên bản chưa có nội dung.</p>
  return (
    <div className="space-y-8 leading-relaxed">
      {content.overview && <Part title="Tóm tắt"><p className="max-w-[72ch] whitespace-pre-line">{content.overview}</p></Part>}
      {content.decisions.length > 0 && <Part title="Quyết định">
        <ol className="sheet [--sheet-margin:3.25rem]">
          {content.decisions.map((item, index) => <li key={index} className="sheet-row"><span>{index + 1}</span><p>{item.text}{source(item.evidence)}</p></li>)}
        </ol>
      </Part>}
      {content.topics.length > 0 && <Part title="Nội dung thảo luận">
        <div className="space-y-6">
          {content.topics.map((topic, index) => <div key={index} className="space-y-2">
            <h3 className="font-semibold">{topic.title}{source(topic.evidence)}</h3>
            <ul className="max-w-[72ch] list-disc space-y-1.5 pl-5 marker:text-primary">
              {topic.points.map((point, at) => <li key={at}>{point.text}{source(point.evidence)}</li>)}
            </ul>
          </div>)}
        </div>
      </Part>}
      {content.openIssues.length > 0 && <Part title="Vấn đề còn mở">
        <ul className="max-w-[72ch] list-disc space-y-1.5 pl-5 marker:text-warning">
          {content.openIssues.map((item, index) => <li key={index}>{item.text}</li>)}
        </ul>
      </Part>}
    </div>
  )
}
