import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AvatarPicker } from '@/components/features/profile/avatar-picker'
import { ChangePasswordForm } from '@/components/features/profile/change-password-form'
import { NudgeSoundSwitch } from '@/components/features/profile/nudge-sound-switch'
import { ProfileForm } from '@/components/features/profile/profile-form'
import { PageHeader } from '@/components/features/shell/page-header'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { authApi, toSessionUser, type UserProfileDto } from '@/lib/api/auth'
import { session } from '@/lib/auth/session'

// SCR-04 Hồ sơ cá nhân (UC-AUTH-05). Lưu xong thì cập nhật session store để đầu trang hiện tên, ảnh mới (bước 4).

const ME = ['me'] as const

export function ProfilePage() {
  const queryClient = useQueryClient()
  const me = useQuery({ queryKey: ME, queryFn: authApi.me })

  function applied(profile: UserProfileDto) {
    queryClient.setQueryData(ME, profile)
    session.setAuthenticated(toSessionUser(profile))
  }

  return (
    <section className="mx-auto max-w-2xl space-y-6">
      <PageHeader title="Hồ sơ cá nhân" />
      {me.isPending && <Skeleton aria-label="Đang tải hồ sơ" className="h-48" />}
      {me.isError && (
        <div role="alert" className="space-y-2">
          <p>{me.error.message}</p>
          <Button onClick={() => void me.refetch()}>Thử lại</Button>
        </div>
      )}
      {me.isSuccess && (
        <>
          <div className="space-y-4 rounded-lg border bg-card p-6">
            <AvatarPicker profile={me.data} onChanged={applied} />
            {/* Đổi key theo version để form nhận giá trị mới sau khi tải lại (E2). */}
            <ProfileForm key={me.data.version} profile={me.data} onSaved={applied}
              onConflict={() => void me.refetch()} />
          </div>
          <div className="space-y-4 rounded-lg border bg-card p-6">
            <h2 className="font-semibold">Đổi mật khẩu</h2>
            <ChangePasswordForm />
          </div>
        </>
      )}
      <div className="space-y-4 rounded-lg border bg-card p-6">
        <h2 className="font-semibold">Nhắc tập trung</h2>
        <NudgeSoundSwitch />
      </div>
    </section>
  )
}
