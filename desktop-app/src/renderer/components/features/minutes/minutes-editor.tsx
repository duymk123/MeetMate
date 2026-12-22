import { useQueryClient } from '@tanstack/react-query'
import { ArrowDown, ArrowUp, Plus, Trash2 } from 'lucide-react'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { toast } from 'sonner'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { Panel } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Textarea } from '@/components/ui/textarea'
import { useAction } from '@/hooks/use-api'
import { ApiError } from '@/lib/api/errors'
import { minutesApi, minutesKeys, type MinutesContent, type MinutesVersion } from '@/lib/api/minutes'
import {
  LIMITS, minutesDrafts, move, newItem, newTopic, toContent, toDraft, untitledTopic, type Draft, type DraftItem, type SavedDraft,
} from '@/lib/minutes/draft'

type Section = keyof Draft
const SECTIONS: { key: Section; label: string }[] = [
  { key: 'overview', label: 'Tóm tắt' }, { key: 'decisions', label: 'Quyết định' },
  { key: 'topics', label: 'Nội dung thảo luận' }, { key: 'openIssues', label: 'Vấn đề còn mở' },
]

/** Chế độ sửa của SCR-13 (UC-SUM-03). Ý trống bị bỏ khi lưu. */
export function MinutesEditor({ meetingId, current, onDone }: {
  meetingId: string; current: MinutesVersion | null; onDone(): void
}) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [state, setState] = useState<SavedDraft>(() =>
    minutesDrafts.get(meetingId) ?? { base: current?.versionNumber ?? null, draft: toDraft(current?.content) })
  const [initial] = useState(() => JSON.stringify(toContent(toDraft(current?.content))))
  const [newer, setNewer] = useState<MinutesVersion | null>(null)
  const [problem, setProblem] = useState('')
  const [discarding, setDiscarding] = useState(false)
  const { draft } = state
  const dirty = JSON.stringify(toContent(draft)) !== initial
  const keep = useRef(true)
  // Giữ nháp khi mở màn hình khác; lưu xong hoặc bỏ thì thôi.
  useEffect(() => {
    if (keep.current && dirty) minutesDrafts.set(meetingId, state)
  }, [dirty, meetingId, state])

  const set = <K extends Section>(key: K, value: Draft[K]) =>
    setState((now) => ({ ...now, draft: { ...now.draft, [key]: value } }))
  const finish = () => {
    keep.current = false
    minutesDrafts.clear(meetingId)
    onDone()
  }

  const save = () => run(async () => {
    if (untitledTopic(draft)) return setProblem('Có chủ đề chưa có tên. Đặt tên hoặc xóa chủ đề đó rồi lưu lại.')
    setProblem('')
    try {
      const saved = await minutesApi.save(meetingId, state.base, toContent(draft))
      client.setQueryData(minutesKeys.view(meetingId), saved)
      void client.invalidateQueries({ queryKey: minutesKeys.versions(meetingId) })
      toast.success('Đã lưu phiên bản ' + (saved.latestVersionNumber ?? '') + '.')
      finish()
    } catch (error) {
      if (!(error instanceof ApiError) || error.code !== 'CONCURRENT_UPDATE') throw error
      // E2: lấy bản mới nhất để chủ trì chọn giữ phần nào. Lần lưu sau dựa trên bản này.
      const latest = await minutesApi.view(meetingId)
      setNewer(latest.minutes ?? null)
      setState((now) => ({ ...now, base: latest.latestVersionNumber ?? null }))
    }
  })

  const theirs = newer && toDraft(newer.content)
  const take = (key: Section) => { if (newer) set(key, toDraft(newer.content)[key]) }

  return (
    <div className="space-y-5">
      <div className="sticky top-0 z-10 flex flex-wrap items-center gap-2 bg-background py-2">
        <p className="mr-auto text-sm text-muted-foreground">Bản đang sửa chỉ nằm trong bộ nhớ. Lưu trước khi tắt MeetMate.</p>
        <Button variant="outline" disabled={busy} onClick={() => dirty ? setDiscarding(true) : finish()}>Bỏ thay đổi</Button>
        <Button disabled={busy} onClick={() => void save()}>{busy ? 'Đang lưu…' : 'Lưu biên bản'}</Button>
      </div>
      {problem && <p role="alert" className="text-sm text-destructive">{problem}</p>}
      {newer && theirs && <section role="alert" className="space-y-3 rounded-lg border border-warning/40 bg-warning/8 p-5">
        <h2 className="font-semibold">Có phiên bản {newer.versionNumber} mới hơn, {newer.source === 'AI' ? 'do AI vừa tạo' : 'vừa được lưu ở máy khác'}</h2>
        <p className="text-sm">Bản của bạn vẫn còn bên dưới. Phần nào muốn dùng theo phiên bản mới thì bấm lấy phần đó, rồi lưu lại.</p>
        <ul className="divide-y divide-warning/25">
          {SECTIONS.map(({ key, label }) => <li key={key} className="flex items-start gap-4 py-3">
            <details className="min-w-0 flex-1 text-sm">
              <summary className="cursor-pointer font-medium">{label} trong phiên bản mới</summary>
              <div className="pt-2"><Preview content={newer.content} section={key} /></div>
            </details>
            <Button size="sm" variant="outline" disabled={busy} aria-label={'Lấy phần ' + label + ' của phiên bản mới'} onClick={() => take(key)}>Lấy phần này</Button>
          </li>)}
        </ul>
        <Button size="sm" variant="ghost" onClick={() => setNewer(null)}>Đã chọn xong</Button>
      </section>}

      <Panel title="Tóm tắt">
        <Textarea aria-label="Tóm tắt" className="min-h-28" maxLength={LIMITS.overview} value={draft.overview} disabled={busy}
          onChange={(event) => set('overview', event.target.value)} />
      </Panel>
      <Panel title="Quyết định">
        <Items label="Quyết định" items={draft.decisions} max={LIMITS.items} disabled={busy} onChange={(items) => set('decisions', items)} />
      </Panel>
      <Panel title="Nội dung thảo luận">
        {draft.topics.map((topic, index) => {
          const name = 'Chủ đề ' + (index + 1)
          const change = (next: Partial<typeof topic>) =>
            set('topics', draft.topics.map((item) => item.key === topic.key ? { ...item, ...next } : item))
          return <section key={topic.key} aria-label={name} className="space-y-3 rounded-md border p-4">
            <Row name={name.toLowerCase()} index={index} count={draft.topics.length} disabled={busy}
              onMove={(step) => set('topics', move(draft.topics, index, step))}
              onRemove={() => set('topics', draft.topics.filter((item) => item.key !== topic.key))}>
              <Input aria-label={'Tên ' + name.toLowerCase()} placeholder="Tên chủ đề" className="font-medium" maxLength={LIMITS.title}
                value={topic.title} disabled={busy} onChange={(event) => change({ title: event.target.value })} />
            </Row>
            <div className="pl-4"><Items label={'Ý của chủ đề ' + (index + 1)} items={topic.points} max={LIMITS.points} disabled={busy} onChange={(points) => change({ points })} /></div>
          </section>
        })}
        <Button size="sm" variant="outline" disabled={busy || draft.topics.length >= LIMITS.items} onClick={() => set('topics', [...draft.topics, newTopic()])}><Plus aria-hidden />Thêm chủ đề</Button>
      </Panel>
      <Panel title="Vấn đề còn mở">
        <Items label="Vấn đề" items={draft.openIssues} max={LIMITS.items} disabled={busy} onChange={(items) => set('openIssues', items)} />
      </Panel>
      <ConfirmDialog open={discarding} title="Bỏ các thay đổi?" description="Nội dung bạn vừa sửa sẽ mất, biên bản giữ nguyên phiên bản đang có."
        confirmLabel="Bỏ thay đổi" cancelLabel="Sửa tiếp" destructive onConfirm={finish} onClose={() => setDiscarding(false)} />
    </div>
  )
}

function Items({ label, items, max, disabled, onChange }: {
  label: string; items: DraftItem[]; max: number; disabled: boolean; onChange(items: DraftItem[]): void
}) {
  return <div className="space-y-2">
    {items.map((item, index) => <Row key={item.key} name={label.toLowerCase() + ' ' + (index + 1)} index={index} count={items.length} disabled={disabled}
      onMove={(step) => onChange(move(items, index, step))} onRemove={() => onChange(items.filter((other) => other.key !== item.key))}>
      <Textarea aria-label={label + ' ' + (index + 1)} rows={1} className="min-h-9" maxLength={LIMITS.text} value={item.text} disabled={disabled}
        onChange={(event) => onChange(items.map((other) => other.key === item.key ? { ...other, text: event.target.value } : other))} />
    </Row>)}
    <Button size="sm" variant="ghost" disabled={disabled || items.length >= max} aria-label={'Thêm ' + label.toLowerCase()} onClick={() => onChange([...items, newItem()])}><Plus aria-hidden />Thêm ý</Button>
  </div>
}

function Row({ name, index, count, disabled, onMove, onRemove, children }: {
  name: string; index: number; count: number; disabled: boolean; onMove(step: 1 | -1): void; onRemove(): void; children: ReactNode
}) {
  return <div className="flex items-start gap-1">
    <div className="min-w-0 flex-1">{children}</div>
    <Button type="button" size="icon-sm" variant="ghost" aria-label={'Đưa ' + name + ' lên'} disabled={disabled || index === 0} onClick={() => onMove(-1)}><ArrowUp aria-hidden /></Button>
    <Button type="button" size="icon-sm" variant="ghost" aria-label={'Đưa ' + name + ' xuống'} disabled={disabled || index === count - 1} onClick={() => onMove(1)}><ArrowDown aria-hidden /></Button>
    <Button type="button" size="icon-sm" variant="ghost" aria-label={'Xóa ' + name} disabled={disabled} onClick={onRemove}><Trash2 aria-hidden /></Button>
  </div>
}

function Preview({ content, section }: { content: MinutesContent; section: Section }) {
  if (section === 'overview') return <p className="whitespace-pre-line">{content.overview || 'Trống'}</p>
  const lines = section === 'topics'
    ? content.topics.flatMap((topic) => [topic.title, ...topic.points.map((point) => '  ' + point.text)])
    : content[section].map((item) => item.text)
  return lines.length ? <ul className="space-y-1">{lines.map((line, index) => <li key={index} className={line.startsWith('  ') ? 'pl-4' : ''}>{line}</li>)}</ul> : <p>Trống</p>
}
