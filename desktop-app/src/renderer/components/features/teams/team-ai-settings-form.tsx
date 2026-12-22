import { useId, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { aiApi, type LlmModeAvailability } from '@/lib/api/ai'
import { ApiError } from '@/lib/api/errors'
import {
  SAVED_FOR_NEW_MEETINGS, teamSettings, type LlmMode, type TeamSettings, type UpdateTeamSettings,
} from '@/lib/api/team-settings'
import type { TeamDetail } from '@/lib/api/teams'
import { confirmer } from '@/lib/confirmer'
import { managesTeam } from '@/lib/teams/roles'

const MODES: { value: LlmMode; label: string; hint: string }[] = [
  {
    value: 'EXTERNAL_API', label: 'LLM bên ngoài',
    hint: 'Nội dung phiên âm được gửi tới nhà cung cấp LLM bên ngoài để tóm tắt.',
  },
  { value: 'INTERNAL', label: 'LLM nội bộ', hint: 'Tóm tắt bằng model chạy nội bộ của hệ thống.' },
]

// Giá trị cho phép theo C13. 'none' là không tự xóa biên bản (null trong API).
const TRANSCRIPT_DAYS = [30, 90, 180, 365]
const MINUTES_DAYS = ['180', '365', 'none']

type ModesQuery = { data: LlmModeAvailability[] | undefined; isError: boolean; refetch: () => unknown }

/** UC-TEAM-07, tab "AI và lưu trữ" của SCR-07. Thành viên thường chỉ xem. */
export function TeamAiSettingsForm({ team }: { team: TeamDetail }) {
  const settings = useQuery({ queryKey: ['teams', team.teamId, 'settings'], queryFn: teamSettings(team.teamId).settings })
  const modes = useQuery({ queryKey: ['ai', 'llm-modes'], queryFn: aiApi.llmModes, staleTime: 60_000 })
  if (settings.isPending) return <Skeleton className="h-40" aria-label="Đang tải cài đặt AI và lưu trữ" />
  if (settings.isError) {
    return <div role="alert">{settings.error.message} <Button onClick={() => settings.refetch()}>Thử lại</Button></div>
  }
  return <SettingsEditor key={settings.data.version} team={team} saved={settings.data} modes={modes} />
}

function SettingsEditor({ team, saved, modes }: { team: TeamDetail; saved: TeamSettings; modes: ModesQuery }) {
  const id = useId()
  const client = useQueryClient()
  const { busy, run } = useAction()
  const editable = managesTeam(team.myRole)
  const savedMinutes = saved.minutesRetentionDays ?? null
  const [llmMode, setLlmMode] = useState(saved.llmMode)
  const [transcriptDays, setTranscriptDays] = useState(saved.transcriptRetentionDays)
  const [minutesDays, setMinutesDays] = useState<number | null>(savedMinutes)

  // Chỉ hiện chế độ admin đã bật (UC-ADM-02), luôn giữ chế độ nhóm đang dùng để không mất giá trị hiện tại.
  const enabled = new Set(modes.data?.filter(item => item.enabled).map(item => item.mode) ?? [])
  const options = MODES.filter(option => option.value === saved.llmMode || enabled.has(option.value))
  const changed = llmMode !== saved.llmMode || transcriptDays !== saved.transcriptRetentionDays
    || minutesDays !== savedMinutes

  async function save(event: FormEvent) {
    event.preventDefault()
    const shorter = [
      transcriptDays < saved.transcriptRetentionDays && 'phiên âm',
      (minutesDays ?? Infinity) < (savedMinutes ?? Infinity) && 'biên bản',
    ].filter(Boolean)
    if (shorter.length > 0 && !await confirmer.ask(
      `Cuộc họp tạo sau khi lưu sẽ bị xóa ${shorter.join(' và ')} sớm hơn. `
      + 'Cuộc họp đã tạo giữ thời gian lưu cũ.', { title: 'Giảm thời gian lưu?', confirmLabel: 'Lưu', destructive: true })) return
    const body: UpdateTeamSettings = {
      llmMode, transcriptRetentionDays: transcriptDays, minutesRetentionDays: minutesDays, version: saved.version,
    }
    await run(async () => {
      try {
        return await teamSettings(team.teamId).saveSettings(body)
      } catch (error) {
        if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
          void client.invalidateQueries({ queryKey: ['teams', team.teamId, 'settings'] })
        }
        // Admin vừa tắt chế độ đã chọn: tải lại danh sách để chế độ đó biến khỏi form.
        if (error instanceof ApiError && error.code === 'LLM_MODE_UNAVAILABLE') {
          void client.invalidateQueries({ queryKey: ['ai', 'llm-modes'] })
        }
        throw error
      }
    }, updated => {
      client.setQueryData(['teams', team.teamId, 'settings'], updated)
      toast.success(SAVED_FOR_NEW_MEETINGS)
    })
  }

  const locked = !editable || busy
  return (
    <form onSubmit={event => void save(event)} className="space-y-6">
      <section className="space-y-3">
        <h2 id={id + '-llm'} className="text-lg font-semibold">Chế độ LLM tóm tắt biên bản</h2>
        {modes.isError && (
          <div role="alert">
            Không tải được danh sách chế độ LLM, đang chỉ hiện chế độ nhóm đang dùng.{' '}
            <Button type="button" onClick={() => modes.refetch()}>Tải lại</Button>
          </div>
        )}
        <RadioGroup aria-labelledby={id + '-llm'} value={llmMode} disabled={locked}
          onValueChange={value => setLlmMode(value as LlmMode)}>
          {options.map(option => (
            <div key={option.value} className="flex items-start gap-3">
              <RadioGroupItem id={id + '-' + option.value} value={option.value} aria-describedby={id + '-' + option.value + '-hint'} />
              <div>
                <Label htmlFor={id + '-' + option.value}>{option.label}</Label>
                <p id={id + '-' + option.value + '-hint'} className="text-sm text-muted-foreground">{option.hint}</p>
              </div>
            </div>
          ))}
        </RadioGroup>
      </section>

      <section className="space-y-3">
        <h2 id={id + '-transcript'} className="text-lg font-semibold">Thời gian lưu phiên âm</h2>
        <RadioGroup aria-labelledby={id + '-transcript'} value={String(transcriptDays)} disabled={locked}
          onValueChange={value => setTranscriptDays(Number(value))} className="flex flex-wrap gap-4">
          {TRANSCRIPT_DAYS.map(days => (
            <div key={days} className="flex items-center gap-2">
              <RadioGroupItem id={id + '-transcript-' + days} value={String(days)} />
              <Label htmlFor={id + '-transcript-' + days}>{days} ngày</Label>
            </div>
          ))}
        </RadioGroup>
      </section>

      <section className="space-y-3">
        <h2 id={id + '-minutes'} className="text-lg font-semibold">Thời gian lưu biên bản</h2>
        <RadioGroup aria-labelledby={id + '-minutes'} value={minutesDays === null ? 'none' : String(minutesDays)}
          disabled={locked} onValueChange={value => setMinutesDays(value === 'none' ? null : Number(value))}
          className="flex flex-wrap gap-4">
          {MINUTES_DAYS.map(value => (
            <div key={value} className="flex items-center gap-2">
              <RadioGroupItem id={id + '-minutes-' + value} value={value} />
              <Label htmlFor={id + '-minutes-' + value}>{value === 'none' ? 'Không tự xóa' : value + ' ngày'}</Label>
            </div>
          ))}
        </RadioGroup>
      </section>

      {editable && (
        <div className="space-y-2">
          <Button type="submit" disabled={busy || !changed}>{busy ? 'Đang lưu…' : 'Lưu'}</Button>
          <p className="text-sm text-muted-foreground">
            Thay đổi chỉ áp dụng cho cuộc họp tạo sau khi lưu. Cuộc họp đã tạo giữ cài đặt cũ.
          </p>
        </div>
      )}
    </form>
  )
}
