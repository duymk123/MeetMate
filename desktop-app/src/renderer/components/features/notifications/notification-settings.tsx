import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { toast } from 'sonner'
import { LoadError } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useAction } from '@/hooks/use-api'
import { notificationKeys, notificationsApi, type PreferencesDto } from '@/lib/api/notifications'
import { NOTIFICATION_GROUPS } from '@/lib/notifications/labels'

type Item = PreferencesDto['items'][number]

/** Tab "Cài đặt" của SCR-18 (UC-NOTI-03). Thông báo trong app luôn bật. */
export function NotificationSettings() {
  const preferences = useQuery({ queryKey: notificationKeys.preferences, queryFn: notificationsApi.preferences })
  if (preferences.isPending) return <Skeleton className="h-96" aria-label="Đang tải cài đặt thông báo" />
  if (preferences.isError) return <LoadError error={preferences.error} onRetry={() => void preferences.refetch()} />
  return <Editor key={JSON.stringify(preferences.data.items)} saved={preferences.data.items} />
}

function Editor({ saved }: { saved: Item[] }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [items, setItems] = useState(saved)
  const changed = items.filter((item) => {
    const before = saved.find((other) => other.type === item.type)
    return before?.email !== item.email || before.osNotification !== item.osNotification
  })
  const set = (type: string, change: Partial<Item>) => setItems((now) => now.map((item) => item.type === type ? { ...item, ...change } : item))
  const save = () => run(() => notificationsApi.savePreferences(changed), (result) => {
    client.setQueryData(notificationKeys.preferences, result)
    toast.success('Đã lưu cài đặt thông báo.')
  })
  return (
    <div className="max-w-3xl space-y-4">
      <p className="text-sm text-muted-foreground">Thông báo trong MeetMate luôn bật. Bạn chọn thêm loại nào gửi qua email hoặc hiện ở góc màn hình Windows.</p>
      <div className="overflow-hidden rounded-lg border bg-card">
        <table className="w-full text-sm">
          <thead><tr className="border-b text-left">
            <th scope="col" className="px-5 py-3 font-medium">Loại thông báo</th>
            <th scope="col" className="w-28 px-3 py-3 text-center font-medium">Email</th>
            <th scope="col" className="w-28 px-3 py-3 text-center font-medium">Windows</th>
          </tr></thead>
          {NOTIFICATION_GROUPS.map((group) => {
            const rows = items.filter((item) => item.type in group.types)
            return rows.length > 0 && <tbody key={group.title} className="border-b last:border-0">
              <tr className="bg-muted/60"><th scope="rowgroup" colSpan={3} className="px-5 py-2 text-left font-semibold">{group.title}</th></tr>
              {rows.map((item) => {
                const name = group.types[item.type]!
                const locked = item.type === 'TEAM_INVITED'
                return <tr key={item.type} className="border-t">
                  <th scope="row" className="px-5 py-2.5 text-left font-normal">{name}{locked && <span className="block text-muted-foreground">Email lời mời không tắt được, vì người chưa có tài khoản chỉ nhận qua email.</span>}</th>
                  <td className="text-center"><input type="checkbox" className="size-4 accent-primary" aria-label={'Email: ' + name} disabled={busy || locked} checked={item.email} onChange={(event) => set(item.type, { email: event.target.checked })} /></td>
                  <td className="text-center"><input type="checkbox" className="size-4 accent-primary" aria-label={'Windows: ' + name} disabled={busy} checked={item.osNotification} onChange={(event) => set(item.type, { osNotification: event.target.checked })} /></td>
                </tr>
              })}
            </tbody>
          })}
        </table>
      </div>
      <Button disabled={busy || changed.length === 0} onClick={() => void save()}>{busy ? 'Đang lưu…' : 'Lưu'}</Button>
    </div>
  )
}
