import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { authApi, type UserProfileDto } from '@/lib/api/auth'
import { ApiError } from '@/lib/api/errors'

// Sửa họ tên, tên hiển thị ở SCR-04 (UC-AUTH-05 bước 2 đến 4). Gửi kèm `version`; sửa đồng thời từ máy khác thì
// auth-service trả CONCURRENT_UPDATE và màn hình tải lại (E2). Email chỉ xem.

const schema = z.object({
  fullName: z.string().trim().min(2, 'Họ tên cần từ 2 đến 100 ký tự.').max(100, 'Họ tên cần từ 2 đến 100 ký tự.'),
  displayName: z.string().trim().min(2, 'Tên hiển thị cần từ 2 đến 50 ký tự.').max(50, 'Tên hiển thị cần từ 2 đến 50 ký tự.'),
})
type Values = z.infer<typeof schema>

interface ProfileFormProps {
  profile: UserProfileDto
  onSaved(profile: UserProfileDto): void
  /** Hồ sơ đã bị sửa ở nơi khác: tải lại. */
  onConflict(): void
}

export function ProfileForm({ profile, onSaved, onConflict }: ProfileFormProps) {
  const {
    register,
    handleSubmit,
    setError,
    formState: { errors, isSubmitting, isDirty },
  } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { fullName: profile.fullName, displayName: profile.displayName },
  })

  async function submit(values: Values) {
    try {
      onSaved(await authApi.updateMe({ ...values, version: profile.version }))
      toast.success('Đã lưu hồ sơ.')
    } catch (error) {
      if (error instanceof ApiError && error.code === 'CONCURRENT_UPDATE') {
        toast.warning('Hồ sơ vừa được sửa ở nơi khác. Đã tải lại, vui lòng sửa lại.')
        onConflict()
        return
      }
      setError('root', { message: error instanceof Error ? error.message : 'Không lưu được hồ sơ.' })
    }
  }

  return (
    <form noValidate onSubmit={(event) => void handleSubmit(submit)(event)} className="space-y-4">
      <div className="space-y-2">
        <Label htmlFor="profile-email">Email</Label>
        <Input id="profile-email" value={profile.email} readOnly disabled />
      </div>
      <div className="space-y-2">
        <Label htmlFor="profile-full-name">Họ tên</Label>
        <Input id="profile-full-name" autoComplete="name" maxLength={100} aria-invalid={!!errors.fullName}
          {...register('fullName')} />
        {errors.fullName && <p role="alert" className="text-sm text-destructive">{errors.fullName.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="profile-display-name">Tên hiển thị</Label>
        <Input id="profile-display-name" autoComplete="nickname" maxLength={50} aria-describedby="profile-display-name-hint"
          aria-invalid={!!errors.displayName} {...register('displayName')} />
        <p id="profile-display-name-hint" className="text-xs text-muted-foreground">
          AI dùng tên này để nhận ra bạn khi nói và khi được giao việc. Tên mới dùng cho các cuộc họp tạo sau khi đổi;
          phiên âm và biên bản cũ giữ tên cũ.
        </p>
        {errors.displayName && <p role="alert" className="text-sm text-destructive">{errors.displayName.message}</p>}
      </div>
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <Button type="submit" disabled={isSubmitting || !isDirty}>
        {isSubmitting ? 'Đang lưu…' : 'Lưu'}
      </Button>
    </form>
  )
}
