import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query'
import { cn } from 'cn'
import { Bell, CheckCheck } from 'lucide-react'
import { useState } from 'react'
import { useNavigate } from 'react-router'
import { toast } from 'sonner'
import { NotificationSettings } from '@/components/features/notifications/notification-settings'
import { PageHeader } from '@/components/features/shell/page-header'
import { EmptyState, LoadError, Pager } from '@/components/features/shell/states'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { useAction } from '@/hooks/use-api'
import { useUnreadCount } from '@/hooks/use-unread-count'
import { notificationKeys, notificationsApi, type NotificationDto } from '@/lib/api/notifications'
import { formatDateTime } from '@/lib/format'
import { notificationIcon } from '@/lib/notifications/labels'
import { parseDeepLink } from '@shared/deep-link'

/** SCR-18 Thông báo và cài đặt thông báo (UC-NOTI-01 A1, UC-NOTI-03). */
export function NotificationsPage() {
  const unread = useUnreadCount() ?? 0
  const client = useQueryClient()
  const { busy, run } = useAction()
  const readAll = () => run(notificationsApi.markAllRead, () => {
    client.setQueryData(notificationKeys.unreadCount, { unread: 0 })
    void client.invalidateQueries({ queryKey: notificationKeys.lists })
    toast.success('Đã đánh dấu đọc tất cả.')
  })
  return <section className="mx-auto max-w-4xl space-y-6">
    <PageHeader title="Thông báo" description={unread > 0 ? unread + ' thông báo chưa đọc' : 'Bạn đã đọc hết thông báo'}
      actions={<Button variant="outline" disabled={busy || unread === 0} onClick={() => void readAll()}><CheckCheck aria-hidden />Đánh dấu đã đọc tất cả</Button>} />
    <Tabs defaultValue="all" className="gap-5">
      <TabsList><TabsTrigger value="all" className="px-3">Tất cả</TabsTrigger><TabsTrigger value="unread" className="px-3">Chưa đọc</TabsTrigger><TabsTrigger value="settings" className="px-3">Cài đặt</TabsTrigger></TabsList>
      <TabsContent value="all"><NotificationList unreadOnly={false} /></TabsContent>
      <TabsContent value="unread"><NotificationList unreadOnly /></TabsContent>
      <TabsContent value="settings"><NotificationSettings /></TabsContent>
    </Tabs>
  </section>
}

function NotificationList({ unreadOnly }: { unreadOnly: boolean }) {
  const [page, setPage] = useState(0)
  const client = useQueryClient()
  const navigate = useNavigate()
  const list = useQuery({
    queryKey: [...notificationKeys.lists, { unreadOnly, page }],
    queryFn: ({ signal }) => notificationsApi.list(unreadOnly, page, signal),
    placeholderData: keepPreviousData,
  })
  function open(item: NotificationDto) {
    if (!item.read) {
      // Đánh dấu ngầm; lỗi thì thông báo vẫn chưa đọc, không chặn việc mở màn hình.
      notificationsApi.markRead(item.notificationId).then(() => {
        void client.invalidateQueries({ queryKey: notificationKeys.unreadCount })
        void client.invalidateQueries({ queryKey: notificationKeys.lists })
      }).catch(() => undefined)
    }
    const path = parseDeepLink(item.link)
    if (path) void navigate(path)
  }
  if (list.isPending) return <Skeleton className="h-64" aria-label="Đang tải thông báo" />
  if (list.isError) return <LoadError error={list.error} onRetry={() => void list.refetch()} />
  if (list.data.content.length === 0) return <EmptyState icon={Bell} title={unreadOnly ? 'Không có thông báo chưa đọc' : 'Chưa có thông báo nào'}>
    {!unreadOnly && <p>Lời mời họp, biên bản mới và việc được giao sẽ hiện ở đây.</p>}</EmptyState>
  return <div className="space-y-4">
    <ul aria-label="Danh sách thông báo" className="divide-y overflow-hidden rounded-lg border bg-card">
      {list.data.content.map((item) => {
        const Icon = notificationIcon(item.type)
        return <li key={item.notificationId}>
          <button type="button" onClick={() => open(item)} className={cn('flex w-full items-start gap-4 px-5 py-4 text-left outline-none hover:bg-accent focus-visible:ring-[3px] focus-visible:ring-ring/50 focus-visible:ring-inset', !item.read && 'bg-primary/5')}>
            <Icon className={cn('mt-0.5 size-5 shrink-0', item.read ? 'text-muted-foreground' : 'text-primary')} aria-hidden />
            <span className="min-w-0 flex-1 space-y-0.5">
              <span className={cn('block', !item.read && 'font-semibold')}>{item.title}{!item.read && <span className="sr-only"> (chưa đọc)</span>}</span>
              <span className="block text-sm break-words text-muted-foreground">{item.body}</span>
            </span>
            <time dateTime={item.createdAt} className="shrink-0 text-sm text-muted-foreground">{formatDateTime(item.createdAt)}</time>
          </button>
        </li>
      })}
    </ul>
    <Pager page={page} totalPages={list.data.page.totalPages} onChange={setPage} />
  </div>
}
