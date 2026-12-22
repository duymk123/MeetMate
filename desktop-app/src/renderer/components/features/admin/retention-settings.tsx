import { zodResolver } from '@hookform/resolvers/zod'
import { useId, useState, type ReactNode } from 'react'
import { useForm, useWatch, type UseFormRegisterReturn } from 'react-hook-form'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import {
  LLM_MODE_LABELS, adminAiApi, adminAiKeys, failedLlmTests, withAudioRetention, type AiSettings,
} from '@/lib/api/admin-ai'
import { adminFocusApi, adminFocusKeys, type FocusSettings } from '@/lib/api/admin-focus'
import { ApiError } from '@/lib/api/errors'
import {
  AUDIO_RETENTION_DAYS, DISPUTE_WINDOW_DAYS, audioRetentionSchema, disputeWindowsSchema,
  type AudioRetentionValues, type DisputeWindowsValues,
} from '@/schemas/forms'
import { confirmer } from '@/lib/confirmer'

/**
 * UC-ADM-04, tab "Lưu trữ" của SCR-19. Mỗi khối lưu riêng vào service dùng nó (BR-ADM-04): audio ở ai-service,
 * hai hạn giải trình ở focus-service. Một khối lỗi không chặn khối kia.
 */
export function RetentionSettings() {
  return (
    <div className="space-y-10">
      <Block title="Âm thanh cuộc họp">
        <AudioRetention />
      </Block>
      <Block title="Giải trình cảnh báo tập trung">
        <DisputeWindows />
      </Block>
      <p className="text-sm text-muted-foreground">
        Thời gian lưu phiên âm và biên bản do trưởng nhóm chọn trong cài đặt của từng nhóm, quản trị viên không sửa ở
        đây.
      </p>
    </div>
  )
}

function Block({ title, children }: { title: string; children: ReactNode }) {
  const id = useId()
  return (
    <section aria-labelledby={id} className="space-y-3">
      <h2 id={id} className="text-lg font-semibold">{title}</h2>
      {children}
    </section>
  )
}

function AudioRetention() {
  const settings = useQuery({ queryKey: adminAiKeys.settings, queryFn: adminAiApi.settings })
  if (settings.isPending) return <Skeleton className="h-24" aria-label="Đang tải thời gian lưu audio" />
  if (settings.isError) {
    return (
      <div role="alert">
        Không tải được thời gian lưu audio. {settings.error.message}{' '}
        <Button onClick={() => settings.refetch()}>Thử lại</Button>
      </div>
    )
  }
  return <AudioEditor key={settings.data.version} saved={settings.data} />
}

type FailedTests = { days: number; modes: string }

function AudioEditor({ saved }: { saved: AiSettings }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [failed, setFailed] = useState<FailedTests | null>(null)
  const defaults = { audioRetentionDays: String(saved.audioRetentionDays) }
  const { register, handleSubmit, reset, setError, control, formState: { errors } } = useForm<AudioRetentionValues>({
    resolver: zodResolver(audioRetentionSchema), defaultValues: defaults,
  })
  const current = useWatch({ control, name: 'audioRetentionDays' })
  const changed = current.trim() !== defaults.audioRetentionDays

  async function send(days: number, confirmDespiteTestFailure: boolean) {
    setFailed(null)
    await run(async () => {
      try {
        return await adminAiApi.saveSettings(withAudioRetention(saved, days, confirmDespiteTestFailure))
      } catch (error) {
        const tests = failedLlmTests(error)
        if (tests) {
          const modes = tests.map(test => LLM_MODE_LABELS[test.mode] + (test.errorCode ? ` (${test.errorCode})` : ''))
          setFailed({ days, modes: modes.join(', ') || 'chế độ LLM đang bật' })
          return null
        }
        if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
          void client.invalidateQueries({ queryKey: adminAiKeys.settings })
        }
        if (error instanceof ApiError && error.fieldErrors?.some(item => item.field === 'audioRetentionDays')) {
          setError('audioRetentionDays', { message: 'Giá trị không hợp lệ.' })
        }
        throw error
      }
    }, updated => {
      if (!updated) return
      client.setQueryData(adminAiKeys.settings, updated)
      toast.success(updated.audioRetentionDays === 0
        ? 'Đã lưu. Audio bị xóa ngay khi AI xử lý xong cuộc họp.'
        : `Đã lưu. Audio được giữ ${updated.audioRetentionDays} ngày.`)
    })
  }

  const submit = handleSubmit(async ({ audioRetentionDays }) => {
    const days = Number(audioRetentionDays)
    if (days < saved.audioRetentionDays && !await confirmer.ask(shorterAudio(days),
      { title: 'Giảm thời gian lưu audio?', confirmLabel: 'Lưu', destructive: true })) return
    return send(days, false)
  })

  return (
    <form noValidate onSubmit={event => void submit(event)} className="space-y-3">
      <DaysField label="Số ngày giữ audio" error={errors.audioRetentionDays?.message} disabled={busy}
        range={AUDIO_RETENTION_DAYS} field={register('audioRetentionDays', { onChange: () => setFailed(null) })}
        hint={'0 là xóa audio ngay khi AI xử lý xong cuộc họp. Hết hạn thì cuộc họp chỉ còn bản phiên âm, '
          + 'không nghe lại được.'} />
      {failed && (
        <div role="alert" className="space-y-2 rounded-md border border-destructive p-3 text-sm">
          <p>
            Chưa lưu vì gọi thử {failed.modes} bị lỗi. Mỗi lần lưu cấu hình AI, hệ thống gọi thử các chế độ LLM đang
            bật, kể cả khi chỉ đổi thời gian lưu audio.
          </p>
          <div className="flex gap-2">
            <Button type="button" size="sm" disabled={busy} onClick={() => void send(failed.days, true)}>Vẫn lưu</Button>
            <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => setFailed(null)}>Hủy</Button>
          </div>
        </div>
      )}
      <Actions busy={busy} changed={changed} saveLabel="Lưu thời gian lưu audio"
        onReset={() => { reset(defaults); setFailed(null) }} />
    </form>
  )
}

function shorterAudio(days: number): string {
  return days === 0
    ? 'Bạn đang giảm thời gian lưu audio xuống 0 ngày. Audio của các cuộc họp AI đã xử lý xong sẽ bị xóa ở lần dọn dẹp '
      + 'kế tiếp, cuộc họp sau bị xóa audio ngay khi AI xử lý xong. Audio đã xóa không khôi phục được.'
    : `Bạn đang giảm thời gian lưu audio xuống ${days} ngày. Audio cũ hơn ${days} ngày sẽ bị xóa ở lần dọn dẹp kế `
      + 'tiếp và không khôi phục được.'
}

function DisputeWindows() {
  const settings = useQuery({ queryKey: adminFocusKeys.settings, queryFn: adminFocusApi.settings })
  if (settings.isPending) return <Skeleton className="h-40" aria-label="Đang tải hạn giải trình" />
  if (settings.isError) {
    return (
      <div role="alert">
        Không tải được hạn giải trình. {settings.error.message}{' '}
        <Button onClick={() => settings.refetch()}>Thử lại</Button>
      </div>
    )
  }
  return <WindowsEditor key={settings.data.version} saved={settings.data} />
}

function WindowsEditor({ saved }: { saved: FocusSettings }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const defaults = { disputeWindowDays: String(saved.disputeWindowDays), reviewWindowDays: String(saved.reviewWindowDays) }
  const { register, handleSubmit, reset, setError, control, formState: { errors } } = useForm<DisputeWindowsValues>({
    resolver: zodResolver(disputeWindowsSchema), defaultValues: defaults,
  })
  const [dispute, review] = useWatch({ control, name: ['disputeWindowDays', 'reviewWindowDays'] })
  const changed = dispute.trim() !== defaults.disputeWindowDays || review.trim() !== defaults.reviewWindowDays
  const total = disputeWindowsSchema.safeParse({ disputeWindowDays: dispute, reviewWindowDays: review }).success
    ? Number(dispute) + Number(review) : null

  const submit = handleSubmit(async values => {
    const disputeWindowDays = Number(values.disputeWindowDays)
    const reviewWindowDays = Number(values.reviewWindowDays)
    const shorter = [
      disputeWindowDays < saved.disputeWindowDays && `người tham gia chỉ còn ${disputeWindowDays} ngày để giải trình`,
      reviewWindowDays < saved.reviewWindowDays && `chủ trì chỉ còn ${reviewWindowDays} ngày để xử lý giải trình`,
    ].filter(Boolean)
    if (shorter.length > 0 && !await confirmer.ask(
      `Với cuộc họp kết thúc sau lúc lưu, ${shorter.join(' và ')}. `
      + 'Báo cáo đã có giữ hạn cũ.', { title: 'Rút ngắn hạn giải trình?', confirmLabel: 'Lưu' })) return
    await run(async () => {
      try {
        return await adminFocusApi.saveSettings({
          levels: saved.levels, disputeWindowDays, reviewWindowDays, version: saved.version,
        })
      } catch (error) {
        if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
          void client.invalidateQueries({ queryKey: adminFocusKeys.settings })
        }
        for (const field of ['disputeWindowDays', 'reviewWindowDays'] as const) {
          if (error instanceof ApiError && error.fieldErrors?.some(item => item.field === field)) {
            setError(field, { message: 'Giá trị không hợp lệ.' })
          }
        }
        throw error
      }
    }, updated => {
      client.setQueryData(adminFocusKeys.settings, updated)
      toast.success('Đã lưu. Hạn mới áp dụng cho cuộc họp kết thúc sau lúc lưu.')
    })
  })

  return (
    <form noValidate onSubmit={event => void submit(event)} className="space-y-3">
      <DaysField label="Hạn giải trình" error={errors.disputeWindowDays?.message} disabled={busy}
        range={DISPUTE_WINDOW_DAYS} field={register('disputeWindowDays')}
        hint={'Người tham gia giải trình cảnh báo trong bấy nhiêu ngày, tính từ lúc có báo cáo, tức ngay sau khi '
          + 'cuộc họp kết thúc.'} />
      <DaysField label="Hạn chủ trì xử lý giải trình" error={errors.reviewWindowDays?.message} disabled={busy}
        range={DISPUTE_WINDOW_DAYS} field={register('reviewWindowDays')}
        hint="Tính từ lúc hết hạn giải trình. Hết hạn này, dữ liệu giám sát từng người bị xóa, chỉ giữ số liệu không tên." />
      {total !== null && (
        <p className="text-sm">Dữ liệu giám sát từng người bị xóa sau khoảng {total} ngày kể từ khi cuộc họp kết thúc.</p>
      )}
      <Actions busy={busy} changed={changed} saveLabel="Lưu hạn giải trình" onReset={() => reset(defaults)} />
      <p className="text-sm text-muted-foreground">
        Hạn của mỗi cuộc họp được tính lúc tạo báo cáo. Báo cáo đã có giữ hạn cũ, hạn mới áp dụng cho cuộc họp kết thúc
        sau lúc lưu.
      </p>
    </form>
  )
}

interface DaysFieldProps {
  label: string
  hint: string
  error?: string
  disabled: boolean
  range: { min: number; max: number }
  field: UseFormRegisterReturn
}

function DaysField({ label, hint, error, disabled, range, field }: DaysFieldProps) {
  const id = useId()
  return (
    <div className="space-y-1">
      <Label htmlFor={id}>{label} (ngày)</Label>
      <Input id={id} type="number" inputMode="numeric" min={range.min} max={range.max} step={1} className="w-28"
        disabled={disabled} aria-invalid={error ? true : undefined}
        aria-describedby={id + '-hint' + (error ? ' ' + id + '-error' : '')} {...field} />
      <p id={id + '-hint'} className="text-sm text-muted-foreground">Từ {range.min} đến {range.max} ngày. {hint}</p>
      {error && <p id={id + '-error'} className="text-sm text-destructive">{error}</p>}
    </div>
  )
}

function Actions({ busy, changed, saveLabel, onReset }: {
  busy: boolean; changed: boolean; saveLabel: string; onReset: () => void
}) {
  return (
    <div className="flex flex-wrap items-center gap-3">
      <Button type="submit" disabled={busy || !changed}>{busy ? 'Đang lưu…' : saveLabel}</Button>
      <Button type="button" variant="outline" disabled={busy || !changed} onClick={onReset}>Hoàn tác</Button>
      {changed && <span className="text-sm">Chưa lưu</span>}
    </div>
  )
}
