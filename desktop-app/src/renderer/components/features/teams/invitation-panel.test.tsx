import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { InvitationPanel } from './invitation-panel'
import { confirmer } from '@/lib/confirmer'
import { session } from '@/lib/auth/session'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

it('kiểm tra email, hiện kết quả, gửi lại, thu hồi và quản lý mã mời', async () => {
  const user = userEvent.setup()
  signInAs(TEST_USERS.user)
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.spyOn(confirmer, 'ask').mockResolvedValue(true)
  let state = ''
  const calls: string[] = []
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    const path = url.pathname.replace('/api/v1/teams/test-team/', '')
    const method = options.method ?? 'GET'
    calls.push(method + ' ' + path)
    const row = { invitationId: 'invite-id', email: 'ha@example.com', status: state, expiresAt: '2027-01-01T00:00:00Z' }
    if (path === 'invitations' && method === 'GET') return Response.json(state ? [row] : [])
    if (path === 'invitations' && method === 'POST') {
      expect(JSON.parse(options.body as string)).toEqual({ emails: ['ha@example.com', 'ha@example.com'] })
      state = 'PENDING'
      return Response.json({ results: [{ email: row.email, outcome: 'INVITED' }, { email: row.email, outcome: 'DUPLICATE' }] })
    }
    if (path.endsWith('/resend')) return Response.json(row)
    if (path.endsWith('/revoke')) state = 'REVOKED'
    if (path === 'invite-code' && method === 'POST') return Response.json({ code: 'ABCDEFGH', expiresAt: row.expiresAt })
    return new Response(null, { status: 204 })
  })
  render(<Providers><InvitationPanel teamId="test-team" /></Providers>)
  await screen.findByText('Chưa có lời mời.')
  const field = screen.getByRole('textbox', { name: 'Email người được mời' })
  await user.type(field, 'sai')
  await user.click(screen.getByRole('button', { name: 'Gửi lời mời' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Email không hợp lệ: sai')
  expect(calls).toEqual(['GET invitations'])
  await user.clear(field)
  await user.type(field, 'ha@example.com, ha@example.com')
  await user.click(screen.getByRole('button', { name: 'Gửi lời mời' }))
  expect(await screen.findByLabelText('Kết quả gửi lời mời')).toHaveTextContent('Trùng trong danh sách')
  await user.click(await screen.findByRole('button', { name: 'Gửi lại' }))
  await screen.findByText('Đã gửi lại lời mời.')
  await user.click(screen.getByRole('button', { name: 'Thu hồi' }))
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Thu hồi' })).not.toBeInTheDocument())
  await user.click(screen.getByRole('button', { name: 'Tạo mã mời mới' }))
  expect(await screen.findByLabelText('Mã mời')).toHaveValue('ABCDEFGH')
  await user.click(screen.getByRole('button', { name: 'Sao chép' }))
  expect(await navigator.clipboard.readText()).toBe('ABCDEFGH')
  await user.click(screen.getByRole('button', { name: 'Tắt mã mời' }))
  await waitFor(() => expect(screen.queryByLabelText('Mã mời')).not.toBeInTheDocument())
  expect(calls).toEqual(expect.arrayContaining(['POST invitations/invite-id/resend', 'POST invitations/invite-id/revoke', 'DELETE invite-code']))
})
