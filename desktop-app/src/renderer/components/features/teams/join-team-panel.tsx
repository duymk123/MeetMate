import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Skeleton } from '@/components/ui/skeleton'
import { myInvitations } from '@/lib/api/invitations'
import type { TeamDetail } from '@/lib/api/teams'
import { useSession } from '@/hooks/use-api'
import { confirmer } from '@/lib/confirmer'

const codeForm = z.object({
  code: z.string().trim().toUpperCase().regex(/^[A-Z0-9]{8}$/, 'Mã mời gồm 8 chữ cái hoặc chữ số.'),
})

export function JoinTeamPanel({ onJoined }: { onJoined: (team: TeamDetail) => void }) {
  const client = useQueryClient()
  const { user } = useSession()
  const key = ['my-invitations', user?.userId]
  const incoming = useQuery({ queryKey: key, queryFn: myInvitations.list, enabled: !!user, refetchInterval: 60_000 })
  const [busy, setBusy] = useState(false)
  const lock = useRef(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const { register, handleSubmit, formState: { errors } } = useForm({
    resolver: zodResolver(codeForm), defaultValues: { code: '' },
  })

  async function respond(action: () => Promise<TeamDetail | void>) {
    if (lock.current) return
    lock.current = true
    setBusy(true)
    setError('')
    setNotice('')
    try {
      const team = await action()
      void client.invalidateQueries({ queryKey: key })
      if (team) onJoined(team)
      else setNotice('Đã từ chối lời mời.')
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Không thể xử lý yêu cầu.')
      void client.invalidateQueries({ queryKey: key })
    } finally {
      setBusy(false)
      lock.current = false
    }
  }

  return (
    <section className="space-y-4 rounded-lg border bg-card p-5">
      <h2 className="font-semibold">Lời mời của tôi</h2>
      {incoming.isPending && <Skeleton className="h-16" aria-label="Đang tải lời mời" />}
      {incoming.isError && <p role="alert">{incoming.error.message} <Button onClick={() => incoming.refetch()}>Tải lại lời mời</Button></p>}
      {incoming.data?.length === 0 && <p className="text-sm text-muted-foreground">Bạn chưa có lời mời đang chờ.</p>}
      {incoming.data && incoming.data.length > 0 && <ul className="divide-y">
        {incoming.data.map(item => <li key={item.invitationId} className="flex flex-wrap items-center justify-between gap-3 py-3">
          <div>
            <strong>{item.teamName}</strong>
            <p className="text-sm text-muted-foreground">{item.invitedByName} mời bạn, hết hạn {new Date(item.expiresAt).toLocaleString('vi-VN')}</p>
          </div>
          <div className="flex gap-2">
            <Button size="sm" disabled={busy} onClick={() => respond(() => myInvitations.accept(item.invitationId))}>Chấp nhận</Button>
            <Button size="sm" variant="outline" disabled={busy} onClick={async () => {
              if (await confirmer.ask('Muốn vào nhóm sau này, bạn cần được mời lại hoặc có mã mời.',
                { title: 'Từ chối lời mời vào ' + item.teamName + '?', confirmLabel: 'Từ chối' })) {
                void respond(() => myInvitations.decline(item.invitationId))
              }
            }}>Từ chối</Button>
          </div>
        </li>)}
      </ul>}
      <form className="space-y-2 border-t pt-4" onSubmit={e => handleSubmit(({ code }) => respond(() => myInvitations.joinByCode(code)))(e)}>
        <Label htmlFor="join-code">Mã mời nhóm</Label>
        <div className="flex gap-2">
          <Input id="join-code" maxLength={8} autoComplete="off" {...register('code')} aria-invalid={!!errors.code} />
          <Button type="submit" variant="outline" disabled={busy}>Tham gia bằng mã</Button>
        </div>
        {errors.code && <p role="alert" className="text-sm text-destructive">{errors.code.message}</p>}
      </form>
      {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
      {notice && <p role="status" className="text-sm">{notice}</p>}
    </section>
  )
}
