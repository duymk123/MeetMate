import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { adminAiApi, adminAiKeys, failedLlmTests, LLM_MODE_LABELS,
  type AiSettings, type LlmTestResult, type UpdateAiSettings } from '@/lib/api/admin-ai'
import { ApiError } from '@/lib/api/errors'
import type { LlmMode } from '@/lib/api/team-settings'
import { aiSettingsSchema, type AiSettingsValues } from '@/schemas/forms'

const selectStyle = 'w-full rounded-md border bg-background px-3 py-2 text-sm'
type Confirmation = { body: UpdateAiSettings; message: string; failed: boolean }

export function AiSettingsPanel() {
  const settings = useQuery({ queryKey: adminAiKeys.settings, queryFn: adminAiApi.settings })
  if (settings.isPending) return <Skeleton className="h-32" aria-label="Đang tải cấu hình AI" />
  if (settings.isError) return <div role="alert">
    {settings.error.message} <Button onClick={() => void settings.refetch()}>Thử lại</Button>
  </div>
  return <AiEditor key={settings.data.version} saved={settings.data} />
}

function Connection({ mode, result, test }: {
  mode: LlmMode; result?: LlmTestResult; test: () => void
}) {
  return <div className="flex flex-wrap items-center justify-between gap-2">
    <span role="status" className={result && !result.ok ? 'text-sm text-destructive' : 'text-sm text-muted-foreground'}>
      {!result ? 'Chưa gọi thử' : result.ok ? 'Kết nối thành công' : 'Lỗi kết nối'}
      {result?.latencyMs != null && ' · ' + result.latencyMs + ' ms'}
      {result?.errorCode && ' · ' + result.errorCode}
    </span>
    <Button type="button" variant="outline" size="sm" onClick={test}
      aria-label={'Gọi thử ' + LLM_MODE_LABELS[mode]}>Gọi thử</Button>
  </div>
}

function AiEditor({ saved }: { saved: AiSettings }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const [tests, setTests] = useState<Partial<Record<LlmMode, LlmTestResult>>>({})
  const { externalApi, internal, stt, promptVersions } = saved
  const options = promptVersions.available ?? [promptVersions.summary, promptVersions.extraction]
  const { register, handleSubmit, formState: { errors, isDirty } } = useForm<AiSettingsValues>({
    resolver: zodResolver(aiSettingsSchema),
    defaultValues: {
      externalEnabled: externalApi.enabled, provider: externalApi.provider ?? '', externalModel: externalApi.model ?? '',
      internalEnabled: internal.enabled, baseUrl: internal.baseUrl ?? '', internalModel: internal.model ?? '',
      sttModel: stt.installedModels.includes(stt.model) ? stt.model : '',
      summary: promptVersions.summary, extraction: promptVersions.extraction,
    },
  })

  function test(mode: LlmMode) {
    void run(() => adminAiApi.test(mode), result => setTests(prev => ({ ...prev, [mode]: result })))
  }

  async function save(body: UpdateAiSettings) {
    setConfirmation(null)
    try {
      const next = await adminAiApi.saveSettings(body)
      client.setQueryData(adminAiKeys.settings, next)
      void client.invalidateQueries({ queryKey: ['ai', 'llm-modes'] })
      toast.success('Đã lưu cấu hình AI cho các lượt xử lý mới.')
    } catch (error) {
      const failures = failedLlmTests(error)
      if (failures) {
        const names = failures.map(t => LLM_MODE_LABELS[t.mode] + (t.errorCode ? ' (' + t.errorCode + ')' : ''))
        setConfirmation({ body, failed: true, message: 'Lỗi kết nối với ' + (names.join(', ') || 'LLM') +
          '. Nếu vẫn lưu, các cuộc họp dùng chế độ này có thể không xử lý được.' })
        return
      }
      if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
        await client.invalidateQueries({ queryKey: adminAiKeys.settings })
      }
      throw error
    }
  }

  const submit = handleSubmit(values => run(async () => {
    const body: UpdateAiSettings = {
      externalApi: { enabled: values.externalEnabled, provider: values.provider || undefined,
        model: values.externalModel || undefined },
      internal: { enabled: values.internalEnabled, baseUrl: values.baseUrl || undefined,
        model: values.internalModel || undefined },
      stt: { model: values.sttModel }, promptVersions: { summary: values.summary, extraction: values.extraction },
      version: saved.version, audioRetentionDays: saved.audioRetentionDays,
    }
    const disabled: LlmMode[] = []
    if (externalApi.enabled && !values.externalEnabled) disabled.push('EXTERNAL_API')
    if (internal.enabled && !values.internalEnabled) disabled.push('INTERNAL')
    if (disabled.length) {
      const counts = await adminAiApi.modeCounts()
      if (!counts || disabled.some(mode => !Number.isInteger(counts[mode]))) {
        throw new Error('Chưa lấy được số nhóm bị ảnh hưởng. Hãy thử lại.')
      }
      const affected = disabled.filter(mode => counts[mode] > 0)
      if (affected.length) {
        const message = affected.map(mode => counts[mode] + ' nhóm đang dùng ' + LLM_MODE_LABELS[mode]).join('. ')
        setConfirmation({ body, failed: false, message: message +
          '. Nếu tắt, cuộc họp đã chọn chế độ đó sẽ không thể tạo tóm tắt bằng AI.' })
        return
      }
    }
    await save(body)
  }))

  return <form className="space-y-4 py-3" onSubmit={submit} noValidate>
    <header className="space-y-1">
      <h2 className="text-lg font-semibold">Cấu hình AI</h2>
      <p className="text-sm text-muted-foreground">Gọi thử dùng cấu hình đã lưu và dữ liệu mẫu.
        Khi lưu, hệ thống kiểm tra từng chế độ đang bật bằng cấu hình mới.</p>
    </header>
    <fieldset className="space-y-4" disabled={busy || !!confirmation}>
      <div className="grid items-start gap-4 md:grid-cols-2">
        <section className="space-y-3 rounded-lg border p-4">
          <label className="flex items-center gap-2 font-semibold">
            <input type="checkbox" {...register('externalEnabled')} />LLM bên ngoài
          </label>
          <p className="text-sm text-muted-foreground">{externalApi.apiKeyConfigured ?
            'Đã cấu hình khóa API' : 'Chưa cấu hình khóa API trên máy chủ'}</p>
          <Label htmlFor="ai-provider">Nhà cung cấp</Label>
          <select id="ai-provider" className={selectStyle} {...register('provider')}>
            <option value="">Chọn nhà cung cấp</option>
            <option value="openai">OpenAI</option><option value="groq">Groq</option>
          </select>
          <Label htmlFor="ai-external-model">Model bên ngoài</Label>
          <Input id="ai-external-model" {...register('externalModel')} />
          <Connection mode="EXTERNAL_API" result={tests.EXTERNAL_API ?? externalApi.lastTest}
            test={() => test('EXTERNAL_API')} />
        </section>
        <section className="space-y-3 rounded-lg border p-4">
          <label className="flex items-center gap-2 font-semibold">
            <input type="checkbox" {...register('internalEnabled')} />LLM nội bộ
          </label>
          <p className="text-sm text-muted-foreground">Dùng API tương thích Chat Completions.</p>
          <Label htmlFor="ai-base">Địa chỉ máy chủ nội bộ</Label>
          <Input id="ai-base" placeholder="http://model:8000/v1" autoComplete="off" {...register('baseUrl')} />
          <Label htmlFor="ai-internal-model">Model nội bộ</Label>
          <Input id="ai-internal-model" {...register('internalModel')} />
          <Connection mode="INTERNAL" result={tests.INTERNAL ?? internal.lastTest} test={() => test('INTERNAL')} />
        </section>
      </div>
      <div className="grid gap-4 rounded-lg border p-4 md:grid-cols-3">
        <div className="space-y-2">
          <Label htmlFor="ai-stt">Model phiên âm (STT)</Label>
          <select className={selectStyle} id="ai-stt" {...register('sttModel')}>
            {!stt.installedModels.includes(stt.model) && <option value="">Chưa cài {stt.model}</option>}
            {stt.installedModels.map(model => <option key={model}>{model}</option>)}
          </select>
        </div>
        {(['summary', 'extraction'] as const).map(kind => <div className="space-y-2" key={kind}>
          <Label htmlFor={'ai-' + kind}>{kind === 'summary' ? 'Prompt tóm tắt' : 'Prompt trích xuất'}</Label>
          <select id={'ai-' + kind} className={selectStyle} {...register(kind)}>
            {options.filter(name => name.startsWith(kind + '-')).map(name => <option key={name}>{name}</option>)}
          </select>
        </div>)}
      </div>
      {Object.entries(errors).map(([name, error]) => <p key={name} role="alert" className="text-sm text-destructive">
        {error.message}
      </p>)}
      {!confirmation && <Button type="submit" disabled={!isDirty}>Lưu cấu hình AI</Button>}
    </fieldset>
    {busy && <p role="status" className="text-sm">Đang kiểm tra cấu hình…</p>}
    {confirmation && <div role="alert" className="space-y-3 rounded-lg border p-4">
      <p>{confirmation.message}</p>
      <div className="flex gap-2">
        <Button type="button" variant="outline" disabled={busy} onClick={() => setConfirmation(null)}>Hủy</Button>
        <Button type="button" disabled={busy} onClick={() => void run(() => save(confirmation.failed
          ? { ...confirmation.body, confirmDespiteTestFailure: true } : confirmation.body))}>
          {confirmation.failed ? 'Vẫn lưu' : 'Xác nhận tắt'}
        </Button>
      </div>
    </div>}
  </form>
}
