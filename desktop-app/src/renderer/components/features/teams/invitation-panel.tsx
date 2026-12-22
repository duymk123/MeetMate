import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { teamInvitations, type InviteCode, type InviteResult } from '@/lib/api/invitations'
import { confirmer } from '@/lib/confirmer'

const emailAddress = z.email().max(254)
const emailForm = z.object({
  addresses: z.string().transform(text => text.split(/[\s,;]+/u).filter(Boolean))
    .pipe(z.array(z.string()).min(1, 'Nhập ít nhất một email.').max(20, 'Mỗi lần mời tối đa 20 email.')
      .superRefine((emails, context) => {
        const invalid = emails.filter(email => !emailAddress.safeParse(email).success)
        if (invalid.length) context.addIssue({ code: 'custom', message: 'Email không hợp lệ: ' + invalid.join(', ') })
      })),
})
const outcomes = { INVITED: 'Đã mời', ALREADY_MEMBER: 'Đã là thành viên', ALREADY_INVITED: 'Đã có lời mời', DUPLICATE: 'Trùng trong danh sách' }
const statuses = { PENDING: 'Đang chờ', EXPIRED: 'Hết hạn', REVOKED: 'Đã thu hồi', ACCEPTED: 'Đã chấp nhận', DECLINED: 'Đã từ chối' }
const expiry = (date: string) => new Date(date).toLocaleString('vi-VN')

export function InvitationPanel({ teamId }: { teamId: string }) {
  const api = teamInvitations(teamId)
  const client = useQueryClient()
  const key = ['teams', teamId, 'invitations']
  const list = useQuery({ queryKey: key, queryFn: api.list, refetchInterval: 60_000 })
  const [results, setResults] = useState<InviteResult[]>([])
  const [code, setCode] = useState<InviteCode | null>(null)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const running = useRef(false)
  const codeField = useRef<HTMLInputElement>(null)
  const { register, handleSubmit, formState: { errors } } = useForm({
    resolver: zodResolver(emailForm), defaultValues: { addresses: '' },
  })

  async function change(action: () => Promise<void>) {
    if (running.current) return
    running.current = true
    setBusy(true)
    setError('')
    setMessage('')
    try {
      await action()
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Thao tác thất bại.')
    } finally {
      await client.invalidateQueries({ queryKey: key })
      running.current = false
      setBusy(false)
    }
  }

  async function copyCode() {
    if (!code) return
    try {
      await navigator.clipboard.writeText(code.code)
      setMessage('Đã sao chép mã mời.')
    } catch {
      codeField.current?.select()
      setMessage('Nhấn Ctrl+C để sao chép mã đã chọn.')
    }
  }

  return (
    <section aria-label="Mời thành viên" className="space-y-6 rounded-lg border bg-card p-5">
      <form className="space-y-2" onSubmit={event => handleSubmit(({ addresses }) => change(async () => {
        setResults([])
        setResults((await api.invite(addresses)).results)
      }))(event)}>
        <Label htmlFor="invite-emails">Email người được mời</Label>
        <textarea id="invite-emails" rows={3} aria-invalid={!!errors.addresses} {...register('addresses')}
          className="w-full rounded-md border border-input bg-card p-2.5 text-sm outline-none focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/50" placeholder="Mỗi email cách nhau bằng dấu phẩy hoặc xuống dòng" />
        {errors.addresses && <p role="alert">{errors.addresses.message || 'Kiểm tra từng địa chỉ email trong danh sách.'}</p>}
        <Button type="submit" disabled={busy}>Gửi lời mời</Button>
      </form>
      {results.length > 0 && <ul aria-label="Kết quả gửi lời mời" aria-live="polite">
        {results.map((item, index) => <li key={index}>{item.email}: {outcomes[item.outcome]}</li>)}
      </ul>}
      <div className="space-y-2">
        <h2 className="font-semibold">Mã mời nhóm</h2>
        {code && <div className="flex flex-wrap items-center gap-2">
          <input ref={codeField} aria-label="Mã mời" readOnly value={code.code} className="w-32 rounded-md border border-input bg-card p-2 text-center font-semibold tracking-widest" />
          <Button variant="outline" onClick={copyCode}>Sao chép</Button>
          <span>Hết hạn {expiry(code.expiresAt)}</span>
        </div>}
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" disabled={busy} onClick={async () => {
            if (await confirmer.ask('Nếu nhóm đang có mã mời, mã đó ngừng dùng được.',
              { title: 'Tạo mã mời mới?', confirmLabel: 'Tạo mã' })) {
              void change(async () => { setCode(await api.generate()) })
            }
          }}>Tạo mã mời mới</Button>
          <Button variant="outline" disabled={busy} onClick={async () => {
            if (await confirmer.ask('Không ai vào nhóm bằng mã này được nữa. Lời mời qua email vẫn còn.',
              { title: 'Tắt mã mời của nhóm?', confirmLabel: 'Tắt mã' })) void change(async () => {
              await api.disable()
              setCode(null)
              setMessage('Đã tắt mã mời.')
            })
          }}>Tắt mã mời</Button>
        </div>
      </div>
      <div className="space-y-2">
        <h2 className="font-semibold">Lời mời qua email</h2>
        {list.isPending && <Skeleton className="h-12" aria-label="Đang tải lời mời" />}
        {list.isError && <p role="alert">{list.error.message} <Button onClick={() => list.refetch()}>Thử lại</Button></p>}
        {list.data?.length === 0 && <p>Chưa có lời mời.</p>}
        {list.data && <ul className="divide-y">{list.data.map(item => {
          const status = item.status
          return <li key={item.invitationId} className="flex flex-wrap items-center justify-between gap-2 py-2">
            <div>{item.email}<p className="text-sm text-muted-foreground">{statuses[status]}, hạn {expiry(item.expiresAt)}</p></div>
            <div className="flex gap-2">
              {(status === 'PENDING' || status === 'EXPIRED') && <Button variant="outline" disabled={busy}
                onClick={() => change(async () => { await api.resend(item.invitationId); setMessage('Đã gửi lại lời mời.') })}>Gửi lại</Button>}
              {status === 'PENDING' && <Button variant="outline" disabled={busy} onClick={async () => {
                if (await confirmer.ask(item.email + ' không dùng lời mời này để vào nhóm được nữa.',
                  { title: 'Thu hồi lời mời?', confirmLabel: 'Thu hồi' })) void change(async () => {
                  await api.revoke(item.invitationId)
                  setMessage('Đã thu hồi lời mời.')
                })
              }}>Thu hồi</Button>}
            </div>
          </li>
        })}</ul>}
      </div>
      {message && <p role="status">{message}</p>}
      {error && <p role="alert">{error}</p>}
    </section>
  )
}
