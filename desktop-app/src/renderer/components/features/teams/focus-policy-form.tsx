import { useId, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { Skeleton } from '@/components/ui/skeleton'
import { Switch } from '@/components/ui/switch'
import { useAction } from '@/hooks/use-api'
import { ApiError } from '@/lib/api/errors'
import { focusApi, type AppCatalog, type AppCategory, type CatalogItem } from '@/lib/api/focus'
import { teamSettings, type FocusLevel, type TeamFocusPolicy } from '@/lib/api/team-settings'
import type { TeamDetail } from '@/lib/api/teams'

const MAX_EXCEPTIONS = 50

const LEVELS: { value: FocusLevel; label: string; hint: string }[] = [
  {
    value: 'LIGHT', label: 'Nhẹ',
    hint: 'Nhắc sau 2 phút, cảnh báo sau thêm 4 phút. Không tương tác: nhắc sau 10 phút, cảnh báo sau thêm 10 phút.',
  },
  {
    value: 'MEDIUM', label: 'Vừa',
    hint: 'Nhắc sau 60 giây, cảnh báo sau thêm 120 giây. Không tương tác: nhắc sau 5 phút, cảnh báo sau thêm 5 phút.',
  },
  {
    value: 'STRICT', label: 'Chặt',
    hint: 'Nhắc sau 30 giây, cảnh báo sau thêm 60 giây. Không tương tác: nhắc sau 150 giây, cảnh báo sau thêm 150 giây.',
  },
]

// Nhóm MEETING luôn hợp lệ (BR-FOCUS-06) nên không có trong danh sách chọn.
const CATEGORIES: { value: Exclude<AppCategory, 'MEETING'>; label: string }[] = [
  { value: 'WORK', label: 'Công việc' },
  { value: 'SOCIAL', label: 'Mạng xã hội, nhắn tin' },
  { value: 'VIDEO', label: 'Video' },
  { value: 'GAME', label: 'Trò chơi' },
  { value: 'OTHER', label: 'Khác' },
]

export const POLICY_SAVED_MESSAGE = 'Đã lưu. Thay đổi chỉ áp dụng cho cuộc họp tạo sau này.'

/** UC-TEAM-06, tab "Giám sát" của SCR-07. Thành viên thường chỉ xem. */
export function FocusPolicyForm({ team }: { team: TeamDetail }) {
  const key = ['teams', team.teamId, 'focus-policy']
  const policy = useQuery({ queryKey: key, queryFn: teamSettings(team.teamId).focusPolicy })
  const catalog = useQuery({ queryKey: ['focus', 'app-catalog'], queryFn: focusApi.appCatalog, staleTime: 5 * 60_000 })
  if (policy.isPending) return <Skeleton className="h-40" aria-label="Đang tải chính sách giám sát" />
  if (policy.isError) {
    return <div role="alert">{policy.error.message} <Button onClick={() => policy.refetch()}>Thử lại</Button></div>
  }
  // Đổi version (vừa lưu, hoặc tải lại sau khi người khác sửa) thì dựng lại form từ giá trị mới.
  return <PolicyEditor key={policy.data.version} team={team} saved={policy.data} catalog={catalog} />
}

type CatalogQuery = {
  data: AppCatalog | undefined
  isPending: boolean
  isError: boolean
  error: Error | null
  refetch: () => unknown
}

function PolicyEditor({ team, saved, catalog }: { team: TeamDetail; saved: TeamFocusPolicy; catalog: CatalogQuery }) {
  const id = useId()
  const client = useQueryClient()
  const { busy, run } = useAction()
  const editable = team.myRole === 'OWNER'
  const [focusEnabled, setFocusEnabled] = useState(saved.focusEnabledByDefault)
  const [cameraAllowed, setCameraAllowed] = useState(saved.cameraAllowed)
  const [level, setLevel] = useState<FocusLevel>(saved.defaultLevel)
  const [selected, setSelected] = useState(() => new Set(saved.appExceptions))

  const known = catalog.data ? new Set(catalog.data.items.map(item => item.itemKey)) : null
  // Admin đã gỡ mục khỏi danh mục thì ngoại lệ đó tự mất (UC-ADM-03); lưu lần sau sẽ bỏ nó.
  const stale = known ? [...selected].filter(key => !known.has(key)) : []
  const exceptions = known ? [...selected].filter(key => known.has(key)) : [...selected]
  const changed = focusEnabled !== saved.focusEnabledByDefault || cameraAllowed !== saved.cameraAllowed
    || level !== saved.defaultLevel || exceptions.length !== saved.appExceptions.length
    || exceptions.some(key => !saved.appExceptions.includes(key))
  const full = exceptions.length >= MAX_EXCEPTIONS

  function toggle(item: CatalogItem, checked: boolean) {
    setSelected(current => {
      const next = new Set(current)
      if (checked) next.add(item.itemKey)
      else next.delete(item.itemKey)
      return next
    })
  }

  async function save(event: FormEvent) {
    event.preventDefault()
    const body: TeamFocusPolicy = {
      focusEnabledByDefault: focusEnabled, cameraAllowed, defaultLevel: level,
      appExceptions: [...exceptions].sort(), version: saved.version,
    }
    await run(async () => {
      try {
        return await teamSettings(team.teamId).saveFocusPolicy(body)
      } catch (error) {
        // Người khác vừa sửa: tải bản mới để trưởng nhóm sửa lại trên đó.
        if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
          void client.invalidateQueries({ queryKey: ['teams', team.teamId, 'focus-policy'] })
        }
        if (error instanceof ApiError && error.code === 'UNKNOWN_APP_CATEGORY') {
          void client.invalidateQueries({ queryKey: ['focus', 'app-catalog'] })
        }
        throw error
      }
    }, updated => {
      client.setQueryData(['teams', team.teamId, 'focus-policy'], updated)
      toast.success(POLICY_SAVED_MESSAGE)
    })
  }

  return (
    <form onSubmit={event => void save(event)} className="space-y-6">
      <fieldset disabled={!editable || busy} className="space-y-6">
        <section className="space-y-3">
          <h2 className="text-lg font-semibold">Mặc định cho cuộc họp mới</h2>
          <div className="flex items-center gap-3">
            <Switch id={id + '-focus'} checked={focusEnabled} onCheckedChange={setFocusEnabled} disabled={!editable || busy} />
            <Label htmlFor={id + '-focus'}>Bật giám sát tập trung</Label>
          </div>
          <div className="space-y-1">
            <div className="flex items-center gap-3">
              <Switch id={id + '-camera'} checked={cameraAllowed} onCheckedChange={setCameraAllowed}
                disabled={!editable || busy} aria-describedby={id + '-camera-hint'} />
              <Label htmlFor={id + '-camera'}>Cho phép chủ trì bật camera</Label>
            </div>
            <p id={id + '-camera-hint'} className="text-sm text-muted-foreground">
              Tắt thì chủ trì không bật được camera ở cuộc họp của nhóm.
            </p>
          </div>
        </section>

        <section className="space-y-3">
          <h2 id={id + '-level'} className="text-lg font-semibold">Mức ngưỡng mặc định</h2>
          <RadioGroup aria-labelledby={id + '-level'} value={level} disabled={!editable || busy}
            onValueChange={value => setLevel(value as FocusLevel)}>
            {LEVELS.map(option => (
              <div key={option.value} className="flex items-start gap-3">
                <RadioGroupItem id={id + '-' + option.value} value={option.value} aria-describedby={id + '-' + option.value + '-hint'} />
                <div>
                  <Label htmlFor={id + '-' + option.value}>{option.label}</Label>
                  <p id={id + '-' + option.value + '-hint'} className="text-sm text-muted-foreground">{option.hint}</p>
                </div>
              </div>
            ))}
          </RadioGroup>
          <p className="text-sm text-muted-foreground">Đây là ngưỡng mặc định của hệ thống, quản trị viên có thể điều chỉnh.</p>
        </section>

        <section className="space-y-3">
          <h2 className="text-lg font-semibold">Ứng dụng ngoại lệ</h2>
          <p className="text-sm text-muted-foreground">
            Ứng dụng được chọn được coi là hợp lệ trong cuộc họp của nhóm. Ứng dụng họp (Zoom, Teams, Google Meet)
            và MeetMate luôn hợp lệ.
          </p>
          <p>Đã chọn {exceptions.length}/{MAX_EXCEPTIONS}</p>
          {catalog.isPending && <Skeleton className="h-24" aria-label="Đang tải danh mục ứng dụng" />}
          {catalog.isError && (
            <div role="alert">
              {catalog.error?.message} <Button type="button" onClick={() => catalog.refetch()}>Tải lại danh mục</Button>
            </div>
          )}
          {catalog.data && CATEGORIES.map(category => {
            const items = catalog.data!.items.filter(item => item.category === category.value)
            if (items.length === 0) return null
            return (
              <fieldset key={category.value} className="space-y-2">
                <legend className="font-medium">{category.label}</legend>
                {items.map(item => {
                  const checked = selected.has(item.itemKey)
                  return (
                    <div key={item.itemKey} className="flex items-center gap-3">
                      <Checkbox id={id + '-app-' + item.itemKey} checked={checked}
                        disabled={!editable || busy || (full && !checked)}
                        onCheckedChange={value => toggle(item, value === true)} />
                      <Label htmlFor={id + '-app-' + item.itemKey}>{item.displayName}</Label>
                    </div>
                  )
                })}
              </fieldset>
            )
          })}
          {stale.length > 0 && (
            <p role="status">
              {stale.length} ứng dụng ngoại lệ không còn trong danh mục hệ thống và sẽ được bỏ khi lưu.
            </p>
          )}
        </section>
      </fieldset>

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
