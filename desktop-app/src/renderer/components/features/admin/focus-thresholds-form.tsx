import { useId, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { adminFocusApi, adminFocusKeys, type FocusSettings } from '@/lib/api/admin-focus'
import { ApiError } from '@/lib/api/errors'
import type { FocusLevel, SignalType } from '@/lib/api/focus'
import {
  FOCUS_LEVELS, LEVEL_LABELS, SIGNALS, THRESHOLD_MAX, THRESHOLD_MIN, fromThresholdDraft, parseSeconds, sameThresholds,
  thresholdErrors, thresholdMin, thresholdPath, toThresholdDraft, type ThresholdDraft, type ThresholdField,
} from '@/lib/focus/admin-rules'
import { SIGNAL_LABELS } from '@/lib/focus/labels'
import { formatDuration } from '@/lib/format'

const FIELDS: { field: ThresholdField; label: string }[] = [
  { field: 'nudgeAfterSeconds', label: 'nhắc sau (giây)' },
  { field: 'warnAfterSeconds', label: 'cảnh báo thêm (giây)' },
]

/** UC-ADM-03: ngưỡng của từng mức cho từng tín hiệu. Hai hạn giải trình thuộc tab "Lưu trữ", gửi lại nguyên giá trị. */
export function FocusThresholdsForm() {
  const settings = useQuery({ queryKey: adminFocusKeys.settings, queryFn: adminFocusApi.settings })
  if (settings.isPending) return <Skeleton className="h-64" aria-label="Đang tải ngưỡng giám sát" />
  if (settings.isError) {
    return (
      <div role="alert">
        Không tải được ngưỡng giám sát. {settings.error.message}{' '}
        <Button onClick={() => settings.refetch()}>Thử lại</Button>
      </div>
    )
  }
  return <ThresholdsEditor key={settings.data.version} saved={settings.data} />
}

function ThresholdsEditor({ saved }: { saved: FocusSettings }) {
  const id = useId()
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [draft, setDraft] = useState<ThresholdDraft>(() => toThresholdDraft(saved.levels))
  const [serverErrors, setServerErrors] = useState<Record<string, string>>({})
  const errors = { ...serverErrors, ...thresholdErrors(draft) }
  const changed = !sameThresholds(draft, saved.levels)
  const levels = fromThresholdDraft(draft)

  function change(level: FocusLevel, signal: SignalType, field: ThresholdField, value: string) {
    setDraft(current => ({
      ...current,
      [level]: { ...current[level], [signal]: { ...current[level][signal], [field]: value } },
    }))
    setServerErrors({})
  }

  async function save(event: FormEvent) {
    event.preventDefault()
    if (!levels) return
    await run(async () => {
      try {
        return await adminFocusApi.saveSettings({
          levels, disputeWindowDays: saved.disputeWindowDays, reviewWindowDays: saved.reviewWindowDays,
          version: saved.version,
        })
      } catch (error) {
        if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
          void client.invalidateQueries({ queryKey: adminFocusKeys.settings })
        }
        if (error instanceof ApiError && error.fieldErrors) {
          setServerErrors(Object.fromEntries(error.fieldErrors.map(item => [item.field, 'Giá trị không hợp lệ.'])))
        }
        throw error
      }
    }, updated => {
      client.setQueryData(adminFocusKeys.settings, updated)
      toast.success('Đã lưu. Ngưỡng mới áp dụng cho cuộc họp bắt đầu sau lúc lưu.')
    })
  }

  return (
    <form noValidate onSubmit={event => void save(event)} aria-labelledby={id + '-title'} className="space-y-4">
      <h2 id={id + '-title'} className="text-lg font-semibold">Ngưỡng theo mức</h2>
      <p className="text-sm text-muted-foreground">
        Nhắc sau: tín hiệu kéo dài bấy nhiêu giây thì nhắc riêng người tham gia. Cảnh báo thêm: sau lời nhắc thêm bấy
        nhiêu giây thì ghi cảnh báo vào báo cáo. Mỗi ô từ {THRESHOLD_MIN} đến {THRESHOLD_MAX} giây; hai tín hiệu
        camera được để cảnh báo thêm là 0, tức cảnh báo ngay khi nhắc. Mức Chặt không dài
        hơn mức Vừa, mức Vừa không dài hơn mức Nhẹ.
      </p>
      {FOCUS_LEVELS.map(level => (
        <table key={level} className="w-full table-fixed text-sm">
          <caption className="text-left font-medium">Mức {LEVEL_LABELS[level]}</caption>
          {/* Cột cố định để dòng báo lỗi xuống hàng trong ô, không đẩy lệch các cột. */}
          <colgroup>
            <col className="w-[34%]" />
            <col className="w-[22%]" />
            <col className="w-[22%]" />
            <col className="w-[22%]" />
          </colgroup>
          <thead>
            <tr className="text-left text-muted-foreground">
              <th scope="col" className="py-1 font-normal">Tín hiệu</th>
              <th scope="col" className="py-1 font-normal">Nhắc sau (giây)</th>
              <th scope="col" className="py-1 font-normal">Cảnh báo thêm (giây)</th>
              <th scope="col" className="py-1 font-normal">Cảnh báo sau</th>
            </tr>
          </thead>
          <tbody>
            {SIGNALS.map(signal => {
              const nudge = parseSeconds(draft[level][signal].nudgeAfterSeconds)
              const warn = parseSeconds(draft[level][signal].warnAfterSeconds, thresholdMin(signal, 'warnAfterSeconds'))
              return (
                <tr key={signal} className="align-top">
                  <th scope="row" className="py-1 pr-2 text-left font-normal">{SIGNAL_LABELS[signal]}</th>
                  {FIELDS.map(({ field, label }) => {
                    const path = thresholdPath(level, signal, field)
                    const error = errors[path]
                    return (
                      <td key={field} className="py-1 pr-2">
                        <Input type="number" inputMode="numeric" min={thresholdMin(signal, field)} max={THRESHOLD_MAX} step={1}
                          className="w-28" disabled={busy}
                          aria-label={`Mức ${LEVEL_LABELS[level]}, ${SIGNAL_LABELS[signal]}: ${label}`}
                          aria-invalid={error ? true : undefined}
                          aria-describedby={error ? id + path : undefined}
                          value={draft[level][signal][field]}
                          onChange={event => change(level, signal, field, event.target.value)} />
                        {error && <p id={id + path} className="mt-1 text-xs text-destructive">{error}</p>}
                      </td>
                    )
                  })}
                  <td className="py-1">{nudge !== null && warn !== null ? formatDuration(nudge + warn) : ''}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
      ))}
      <div className="flex flex-wrap items-center gap-3">
        <Button type="submit" disabled={busy || !changed || !levels}>{busy ? 'Đang lưu…' : 'Lưu ngưỡng'}</Button>
        <Button type="button" variant="outline" disabled={busy || !changed}
          onClick={() => { setDraft(toThresholdDraft(saved.levels)); setServerErrors({}) }}>
          Hoàn tác
        </Button>
        {changed && <span className="text-sm">Chưa lưu</span>}
      </div>
      <p className="text-sm text-muted-foreground">
        Cuộc họp đã bắt đầu giữ ngưỡng đã khóa lúc bắt đầu. Ngưỡng mới áp dụng cho cuộc họp bắt đầu sau lúc lưu.
      </p>
    </form>
  )
}
