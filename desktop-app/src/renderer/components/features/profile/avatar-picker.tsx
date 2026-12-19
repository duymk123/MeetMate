import { useRef, useState } from 'react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { authApi, type UserProfileDto } from '@/lib/api/auth'
import { initials } from '@/lib/initials'

// Ảnh đại diện ở SCR-04 (UC-AUTH-05). Kiểm loại và cỡ file trước khi gửi để báo sớm; auth-service kiểm lại theo chữ
// ký đầu file (E1, INVALID_AVATAR).

const ACCEPTED = ['image/png', 'image/jpeg']
const MAX_BYTES = 2 * 1024 * 1024
const INVALID_MESSAGE = 'Ảnh đại diện cần là file png hoặc jpg, tối đa 2 MB.'

interface AvatarPickerProps {
  profile: UserProfileDto
  onChanged(profile: UserProfileDto): void
}

export function AvatarPicker({ profile, onChanged }: AvatarPickerProps) {
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [broken, setBroken] = useState<string | null>(null)
  const showImage = profile.avatarUrl && broken !== profile.avatarUrl

  async function upload(file: File) {
    setError(null)
    if (!ACCEPTED.includes(file.type) || file.size > MAX_BYTES) {
      setError(INVALID_MESSAGE)
      return
    }
    setBusy(true)
    try {
      onChanged(await authApi.uploadAvatar(file))
      toast.success('Đã đổi ảnh đại diện.')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : INVALID_MESSAGE)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex items-center gap-4">
      {showImage ? (
        <img src={profile.avatarUrl ?? undefined} alt="Ảnh đại diện" className="size-16 rounded-full object-cover"
          onError={() => setBroken(profile.avatarUrl ?? null)} />
      ) : (
        <span aria-hidden className="flex size-16 items-center justify-center rounded-full bg-primary text-xl font-semibold text-primary-foreground">
          {initials(profile.displayName)}
        </span>
      )}
      <div className="space-y-1">
        <label htmlFor="avatar-file" className="sr-only">Chọn ảnh đại diện</label>
        <input id="avatar-file" ref={input} type="file" accept="image/png,image/jpeg" className="hidden"
          onChange={(event) => {
            const file = event.target.files?.[0]
            event.target.value = ''
            if (file) void upload(file)
          }} />
        <Button type="button" variant="outline" size="sm" disabled={busy} onClick={() => input.current?.click()}>
          {busy ? 'Đang tải ảnh…' : 'Đổi ảnh'}
        </Button>
        <p className="text-xs text-muted-foreground">png hoặc jpg, tối đa 2 MB.</p>
        {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
      </div>
    </div>
  )
}
