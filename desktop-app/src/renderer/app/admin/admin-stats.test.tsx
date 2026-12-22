import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'
import type { StatsResource } from '@/lib/api/admin-stats'

const data = {
  users: { totalUsers: 98, newUsers: 17, disabledUsers: 4 },
  teams: { totalTeams: 12, newTeams: 1, averageMembers: 3.5, llmModeCounts: { INTERNAL: 2, EXTERNAL_API: 10 } },
  meetings: { meetingsHeld: 8, totalMinutes: 210, importedMeetings: 2, minutesPublished: 5,
    byStatus: { SCHEDULED: 2, LIVE: 1, PAUSED: 0, ENDED: 6, CANCELLED: 1 } },
  tasks: { tasksCreated: 32, tasksFromAi: 14, completionRate: 0.625, suggestionsAccepted: 4, suggestionsRejected: 1 },
  ai: { audioHoursTranscribed: 2.5, jobsCompleted: 7, jobsFailed: 3,
    failuresByReason: { LLM_UNAVAILABLE: 2, TRANSCRIPTION_FAILED: 1 },
    jobsByLlmMode: { INTERNAL: 6, EXTERNAL_API: 4 } },
}

afterEach(() => {
  session.setAnonymous()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

type Reply = (resource: StatsResource, period: string, signal?: AbortSignal | null) => Response | Promise<Response>
const ok = (resource: StatsResource, period: string) => Response.json({ period, ...data[resource] })

async function openStats(reply: Reply = ok, admin = true) {
  const calls: string[] = []
  const user = userEvent.setup()
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, options: RequestInit) => {
    const match = url.pathname.match(/^\/api\/v1\/admin\/(users|teams|meetings|ai|tasks)\/stats$/)
    if (match) {
      const period = url.searchParams.get('period') ?? ''
      calls.push([options.method, match[1], period].join(' '))
      return reply(match[1] as StatsResource, period, options.signal)
    }
    if (url.pathname.startsWith('/api/v1/teams')) return Response.json({ content: [], page: { totalElements: 0 } })
    if (url.pathname.endsWith('/app-catalog/items')) return Response.json({ catalogVersion: 1, items: [] })
    return Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })
  })
  session.setAuthenticated(admin ? DEV_USERS.admin : DEV_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/admin'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  if (admin) {
    const tab = await screen.findByRole('tab', { name: 'Thống kê' })
    expect(calls).toEqual([])
    await user.click(tab)
  }
  return { user, calls, router }
}

it('chỉ ADMIN mở được tab thống kê', async () => {
  const { calls, router } = await openStats(ok, false)
  await waitFor(() => expect(router.state.location.pathname).not.toBe('/admin'))
  expect(screen.queryByRole('tab', { name: 'Thống kê' })).not.toBeInTheDocument()
  expect(calls).toEqual([])
})

it('đọc đúng năm nguồn trong 30 ngày, tách ngày tạo khỏi ngày kết thúc và định dạng tỉ lệ', async () => {
  const { calls } = await openStats()
  await screen.findByText('Phiên âm thất bại')
  expect(calls.sort()).toEqual(Object.keys(data).map(name => 'GET ' + name + ' 30d').sort())
  expect(screen.getByRole('button', { name: '30 ngày' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getByText('cuộc họp tạo trong kỳ').parentElement).toHaveTextContent('10')
  expect(screen.getByText('Đã kết thúc').parentElement).toHaveTextContent('6')
  expect(screen.getByText('Cuộc họp kết thúc trong kỳ').parentElement).toHaveTextContent('8')
  expect(screen.getByText('62,5%')).toBeInTheDocument()
  expect(screen.getByText('2,5')).toBeInTheDocument()
  expect(screen.getByText('Không kết nối được LLM').parentElement).toHaveTextContent('2')
})

it('một nguồn lỗi vẫn hiện bốn nguồn khác, thử lại riêng ô lỗi', async () => {
  let failed = true
  const { calls, user } = await openStats((resource, period) =>
    resource === 'ai' && failed ? Response.json({}, { status: 503 }) : ok(resource, period))
  const panel = within(screen.getByRole('region', { name: 'Xử lý AI' }))
  await panel.findByText('Không tải được')
  expect(screen.getByText('62,5%')).toBeInTheDocument()
  expect(screen.getByText('Đang họp')).toBeInTheDocument()
  expect(screen.getByText('17')).toBeInTheDocument()
  expect(screen.getByText('12')).toBeInTheDocument()
  failed = false
  await user.click(panel.getByRole('button', { name: 'Thử lại' }))
  await panel.findByText('2,5')
  expect(calls).toHaveLength(6)
  expect(calls[5]).toBe('GET ai 30d')
})

it('gọi song song, hủy lượt cũ khi đổi kỳ và không dùng phản hồi sai kỳ', async () => {
  let previous: AbortSignal | null | undefined
  const { user, calls } = await openStats((resource, period, signal) => {
    if (resource === 'users' && period === '30d') {
      previous = signal
      return new Promise((_, reject) => signal?.addEventListener('abort', () => reject(signal.reason)))
    }
    if (resource === 'teams' && period === '7d') return ok(resource, '30d')
    return ok(resource, period)
  })
  await screen.findByText('Phiên âm thất bại')
  expect(previous?.aborted).toBe(false)
  await user.click(screen.getByRole('button', { name: '7 ngày' }))
  await within(screen.getByRole('region', { name: 'Nhóm' })).findByText('Không tải được')
  expect(previous?.aborted).toBe(true)
  await user.click(screen.getByRole('button', { name: '90 ngày' }))
  await screen.findByText('12')
  for (const period of ['7d', '90d']) {
    expect(calls.filter(call => call.endsWith(period))).toHaveLength(5)
  }
})

it('kỳ trống hiển thị số 0 và không có lỗi', async () => {
  await openStats((resource, period) => resource === 'ai'
    ? Response.json({ period, jobsCompleted: 0, jobsFailed: 0, audioHoursTranscribed: 0 })
    : ok(resource, period))
  await screen.findByText('Không có lỗi trong kỳ.')
  expect(screen.getByText('giờ âm thanh đã phiên âm').parentElement).toHaveTextContent('0')
  expect(screen.queryByText('Không tải được')).not.toBeInTheDocument()
})
