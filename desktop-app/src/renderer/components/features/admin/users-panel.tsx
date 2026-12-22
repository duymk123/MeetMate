import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query'
import { Search, Users } from 'lucide-react'
import { useState } from 'react'
import { toast } from 'sonner'
import { ConfirmDialog } from '@/components/features/shell/confirm-dialog'
import { Field } from '@/components/features/shell/field'
import { EmptyState, LoadError, Pager } from '@/components/features/shell/states'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogTitle } from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { Textarea } from '@/components/ui/textarea'
import { useAction, useSession } from '@/hooks/use-api'
import { useDebounced } from '@/hooks/use-debounced'
import { adminUserKeys, adminUsersApi, type AdminUser } from '@/lib/api/admin-users'
import { formatDateTime } from '@/lib/format'

/** Tab "Người dùng" của SCR-19 (UC-ADM-01): tìm, xem, khóa, mở khóa tài khoản. */
export function UsersPanel() {
  const client = useQueryClient()
  const me = useSession().user?.userId
  const { busy, run } = useAction()
  const [text, setText] = useState('')
  const [status, setStatus] = useState<AdminUser['status'] | ''>('')
  const [page, setPage] = useState(0)
  const [opened, open] = useState<AdminUser | null>(null)
  const [locking, lock] = useState<AdminUser | null>(null)
  const [reason, setReason] = useState('')
  const q = useDebounced(text.trim(), 300)
  const filter = { q: q || undefined, status: status || undefined, page }
  const users = useQuery({ queryKey: adminUserKeys.list(filter), queryFn: ({ signal }) => adminUsersApi.list(filter, signal), placeholderData: keepPreviousData })
  const refresh = () => void client.invalidateQueries({ queryKey: adminUserKeys.all })
  const disable = () => run(() => adminUsersApi.disable(locking!.userId, reason.trim()), () => {
    toast.success('Đã khóa tài khoản ' + locking!.email + '.')
    lock(null)
    setReason('')
    refresh()
  })
  const enable = (user: AdminUser) => run(() => adminUsersApi.enable(user.userId), () => {
    toast.success('Đã mở khóa tài khoản ' + user.email + '.')
    refresh()
  })
  return <section aria-label="Người dùng" className="space-y-4">
    <div className="flex flex-wrap gap-3">
      <div className="relative min-w-56 flex-1">
        <Search className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground" aria-hidden />
        <Input type="search" aria-label="Tìm theo tên hoặc email" placeholder="Tìm theo tên hoặc email" maxLength={100} className="pl-9" value={text} onChange={(event) => { setPage(0); setText(event.target.value) }} />
      </div>
      <Select aria-label="Trạng thái tài khoản" className="w-48" value={status} onChange={(event) => { setPage(0); setStatus(event.target.value as typeof status) }}>
        <option value="">Mọi trạng thái</option><option value="ACTIVE">Đang hoạt động</option><option value="DISABLED">Đã khóa</option>
      </Select>
    </div>
    {users.isPending ? <Skeleton className="h-64" aria-label="Đang tải người dùng" /> : users.isError ? <LoadError error={users.error} onRetry={() => void users.refetch()} />
      : users.data.content.length === 0 ? <EmptyState icon={Users} title="Không có người dùng khớp" />
      : <div className="overflow-x-auto rounded-lg border bg-card">
        <table className="w-full text-sm">
          <thead><tr className="border-b text-left">{['Người dùng', 'Ngày tạo', 'Trạng thái'].map((name) => <th key={name} scope="col" className="px-5 py-3 font-medium">{name}</th>)}<th scope="col"><span className="sr-only">Thao tác</span></th></tr></thead>
          <tbody className="divide-y">
            {users.data.content.map((user) => <tr key={user.userId}>
              <th scope="row" className="px-5 py-3 text-left font-normal">
                <button type="button" className="font-medium hover:text-primary hover:underline" onClick={() => open(user)}>{user.fullName}</button>
                {user.roles.includes('ADMIN') && <Badge variant="info" className="ml-2">Quản trị viên</Badge>}
                <span className="block text-muted-foreground">{user.email}</span>
              </th>
              <td className="px-5 py-3 whitespace-nowrap">{formatDateTime(user.createdAt)}</td>
              <td className="px-5 py-3"><Badge variant={user.status === 'ACTIVE' ? 'success' : 'live'}>{user.status === 'ACTIVE' ? 'Đang hoạt động' : 'Đã khóa'}</Badge></td>
              <td className="px-5 py-3 text-right">
                {user.status === 'DISABLED' ? <Button size="sm" variant="outline" disabled={busy} aria-label={'Mở khóa ' + user.email} onClick={() => void enable(user)}>Mở khóa</Button>
                  : user.userId !== me && <Button size="sm" variant="ghost" disabled={busy} aria-label={'Khóa tài khoản ' + user.email} onClick={() => lock(user)}>Khóa tài khoản</Button>}
              </td>
            </tr>)}
          </tbody>
        </table>
      </div>}
    {users.data && <Pager page={page} totalPages={users.data.page.totalPages} onChange={setPage} />}
    <ConfirmDialog open={locking !== null} title={'Khóa tài khoản ' + (locking?.fullName ?? '') + '?'} confirmLabel="Khóa tài khoản" destructive busy={busy || !reason.trim()}
      description="Người này bị đăng xuất khỏi mọi máy và không đăng nhập được tới khi bạn mở khóa. Họ vẫn là thành viên các nhóm."
      onConfirm={() => void disable()} onClose={() => { lock(null); setReason('') }}>
      <Field id="disable-reason" label="Lý do (bắt buộc)"><Textarea id="disable-reason" maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} /></Field>
    </ConfirmDialog>
    <Dialog open={opened !== null} onOpenChange={(next) => { if (!next) open(null) }}>{opened && <UserDetail user={opened} />}</Dialog>
  </section>
}

function UserDetail({ user }: { user: AdminUser }) {
  const detail = useQuery({ queryKey: adminUserKeys.detail(user.userId), queryFn: ({ signal }) => adminUsersApi.detail(user.userId, signal) })
  return <DialogContent>
    <DialogTitle>{user.fullName}</DialogTitle>
    <DialogDescription>{user.email}</DialogDescription>
    {detail.isPending ? <Skeleton className="h-28" aria-label="Đang tải chi tiết" /> : detail.isError ? <LoadError error={detail.error} onRetry={() => void detail.refetch()} />
      : <dl className="grid grid-cols-[10rem_minmax(0,1fr)] gap-y-2.5 text-sm">
        <dt className="text-muted-foreground">Tên gọi</dt><dd>{detail.data.displayName ?? detail.data.fullName}</dd>
        <dt className="text-muted-foreground">Vai trò</dt><dd>{detail.data.roles.includes('ADMIN') ? 'Quản trị viên' : 'Người dùng'}</dd>
        <dt className="text-muted-foreground">Ngày tạo</dt><dd>{formatDateTime(detail.data.createdAt)}</dd>
        <dt className="text-muted-foreground">Đăng nhập gần nhất</dt><dd>{detail.data.lastLoginAt ? formatDateTime(detail.data.lastLoginAt) : 'Chưa có dữ liệu'}</dd>
        {detail.data.status === 'DISABLED' && <><dt className="text-muted-foreground">Khóa lúc</dt><dd>{detail.data.disabledAt ? formatDateTime(detail.data.disabledAt) : 'Không rõ'}</dd>
          <dt className="text-muted-foreground">Lý do khóa</dt><dd className="break-words">{detail.data.disabledReason ?? 'Không ghi'}</dd></>}
      </dl>}
  </DialogContent>
}
