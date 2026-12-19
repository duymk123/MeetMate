import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { ResolveDisputeForm } from '@/components/features/focus/resolve-dispute-form'
import type { WarningDto } from '@/lib/api/focus'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

const DISPUTED: WarningDto = {
  warningId: 'w1', sessionId: 's1', meetingId: 'm1', userId: 'ha', signal: 'S1_OFF_MEETING_APP', appCategory: 'VIDEO',
  catalogItemName: 'YouTube', startedAt: '2026-12-15T03:00:00Z', endedAt: '2026-12-15T03:04:20Z', durationSeconds: 260,
  confidence: 1, status: 'DISPUTED', dispute: { reason: 'Em mở video demo để trình bày', submittedAt: '2026-12-16T01:00:00Z' },
}

function show(respond: () => Response = () => Response.json({ ...DISPUTED, status: 'DISMISSED' })) {
  const bodies: unknown[] = []
  const onSettled = vi.fn()
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    expect(`${options.method} ${url.pathname}`).toBe('POST /api/v1/focus/warnings/w1/dispute-resolution')
    bodies.push(JSON.parse(String(options.body)))
    return respond()
  })
  session.setAuthenticated(DEV_USERS.user)
  render(<Providers><ResolveDisputeForm warning={DISPUTED} onSettled={onSettled} /></Providers>)
  return { user: userEvent.setup(), bodies, onSettled }
}

it('phải chọn giữ hoặc bỏ rồi mới gửi được', async () => {
  const { user, bodies } = show()
  expect(screen.getByText('Em mở video demo để trình bày')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Gửi quyết định' }))
  expect(await screen.findByText('Chọn giữ hoặc bỏ cảnh báo.')).toBeInTheDocument()
  expect(bodies).toEqual([])
})

it('bỏ cảnh báo kèm phản hồi', async () => {
  const { user, bodies, onSettled } = show()
  await user.click(screen.getByRole('radio', { name: 'Bỏ cảnh báo' }))
  await user.type(screen.getByRole('textbox', { name: 'Phản hồi (không bắt buộc)' }), ' Đồng ý ')
  await user.click(screen.getByRole('button', { name: 'Gửi quyết định' }))
  expect(await screen.findByText('Đã bỏ cảnh báo.')).toBeInTheDocument()
  expect(bodies).toEqual([{ decision: 'DISMISS', response: 'Đồng ý' }])
  expect(onSettled).toHaveBeenCalledOnce()
})

it('phản hồi trống thì không gửi trường response; phản hồi quá 500 ký tự thì báo lỗi', async () => {
  const { user, bodies } = show()
  await user.click(screen.getByRole('radio', { name: 'Giữ cảnh báo' }))
  const box = screen.getByRole('textbox')
  await user.click(box)
  await user.paste('a'.repeat(501))
  await user.click(screen.getByRole('button', { name: 'Gửi quyết định' }))
  expect(await screen.findByText('Phản hồi dài tối đa 500 ký tự.')).toBeInTheDocument()
  await user.clear(box)
  await user.click(screen.getByRole('button', { name: 'Gửi quyết định' }))
  expect(await screen.findByText('Đã giữ cảnh báo.')).toBeInTheDocument()
  expect(bodies).toEqual([{ decision: 'UPHOLD' }])
})

it('hết hạn xử lý thì báo lỗi và để màn hình tải lại', async () => {
  const { user, onSettled } = show(() => Response.json({ code: 'DISPUTE_REVIEW_CLOSED' }, { status: 409 }))
  await user.click(screen.getByRole('radio', { name: 'Giữ cảnh báo' }))
  await user.click(screen.getByRole('button', { name: 'Gửi quyết định' }))
  expect(await screen.findByText('Đã hết hạn xử lý giải trình.')).toBeInTheDocument()
  await waitFor(() => expect(onSettled).toHaveBeenCalledOnce())
})

it('cảnh báo đã xử lý thì chỉ xem', () => {
  render(<Providers><ResolveDisputeForm warning={{ ...DISPUTED, status: 'UPHELD' }} onSettled={vi.fn()} /></Providers>)
  expect(screen.getByText('Chủ trì giữ cảnh báo')).toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
})
