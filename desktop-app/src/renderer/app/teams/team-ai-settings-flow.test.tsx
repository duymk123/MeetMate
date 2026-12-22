import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { confirmer } from '@/lib/confirmer'
import { session } from '@/lib/auth/session'
import type { LlmModeAvailability } from '@/lib/api/ai'
import type { TeamSettings, UpdateTeamSettings } from '@/lib/api/team-settings'
import type { TeamDetail } from '@/lib/api/teams'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

const BOTH_ENABLED: LlmModeAvailability[] = [
  { mode: 'EXTERNAL_API', enabled: true, healthy: true },
  { mode: 'INTERNAL', enabled: true, healthy: false },
]
const ONLY_EXTERNAL: LlmModeAvailability[] = [
  { mode: 'EXTERNAL_API', enabled: true, healthy: true },
  { mode: 'INTERNAL', enabled: false, healthy: false },
]
// Nhóm mới: EXTERNAL_API, phiên âm 90 ngày, biên bản không tự xóa (C04, C13). Server bỏ trường null.
const DEFAULTS: TeamSettings = { llmMode: 'EXTERNAL_API', transcriptRetentionDays: 90, version: 0 }

type Options = {
  role?: TeamDetail['myRole']
  settings?: TeamSettings
  modes?: () => Response
  save?: (body: UpdateTeamSettings) => Response
}

// UC-TEAM-07 ở SCR-07, tab "AI và lưu trữ". Gateway giả theo OpenAPI team-service và ai-service.
async function openAiTab({ role = 'OWNER', settings = DEFAULTS, modes, save }: Options = {}) {
  const user = userEvent.setup()
  const saved: UpdateTeamSettings[] = []
  const calls: string[] = []
  let current = settings
  const detail: TeamDetail = {
    teamId: 'group', name: 'Nhóm đồ án', timezone: 'Asia/Ho_Chi_Minh', ownerId: 'owner',
    myRole: role, memberCount: 2, memberLimit: 50, createdAt: '2026-12-14T00:00:00Z', version: 0,
  }
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, opts: RequestInit) => {
    const path = url.pathname
    calls.push((opts.method ?? 'GET') + ' ' + path)
    switch (path) {
      case '/api/v1/teams/group': return Response.json(detail)
      case '/api/v1/teams/group/focus-policy':
        return Response.json({ focusEnabledByDefault: true, cameraAllowed: true, defaultLevel: 'MEDIUM', appExceptions: [], version: 0 })
      case '/api/v1/focus/app-catalog': return Response.json({ catalogVersion: 1, items: [] })
      case '/api/v1/ai/llm-modes': return modes ? modes() : Response.json(BOTH_ENABLED)
      case '/api/v1/teams/group/settings': {
        if (opts.method !== 'PUT') return Response.json(current)
        const body = JSON.parse(String(opts.body)) as UpdateTeamSettings
        saved.push(body)
        if (save) return save(body)
        current = { ...body, version: body.version + 1 }
        return Response.json(current)
      }
      default: throw new Error('Yêu cầu ngoài hợp đồng: ' + path)
    }
  })
  signInAs(TEST_USERS.user)
  const router = createMemoryRouter(routes, { initialEntries: ['/teams/group/settings'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  await user.click(await screen.findByRole('tab', { name: 'AI và lưu trữ' }))
  await screen.findByRole('radiogroup', { name: 'Thời gian lưu phiên âm' })
  return {
    user, saved, calls,
    changeOnServer: (next: TeamSettings) => { current = next },
  }
}

const radio = (group: string, name: string) =>
  within(screen.getByRole('radiogroup', { name: group })).getByRole('radio', { name })

it('trưởng nhóm đổi chế độ và giảm thời gian lưu thì phải xác nhận trước khi lưu', async () => {
  const { user, saved } = await openAiTab()
  const confirm = vi.spyOn(confirmer, 'ask').mockResolvedValueOnce(false).mockResolvedValueOnce(true)
  expect(await screen.findByRole('radio', { name: 'LLM nội bộ' })).toBeInTheDocument()
  expect(screen.getByText('Nội dung phiên âm được gửi tới nhà cung cấp LLM bên ngoài để tóm tắt.')).toBeInTheDocument()
  expect(radio('Thời gian lưu phiên âm', '90 ngày')).toBeChecked()
  expect(radio('Thời gian lưu biên bản', 'Không tự xóa')).toBeChecked()
  const save = screen.getByRole('button', { name: 'Lưu' })
  expect(save).toBeDisabled()

  await user.click(screen.getByRole('radio', { name: 'LLM nội bộ' }))
  await user.click(radio('Thời gian lưu phiên âm', '30 ngày'))
  await user.click(radio('Thời gian lưu biên bản', '365 ngày'))
  await user.click(save)
  expect(confirm).toHaveBeenLastCalledWith(expect.stringContaining('sẽ bị xóa phiên âm và biên bản sớm hơn'), expect.anything())
  expect(saved).toEqual([])

  await user.click(save)
  await vi.waitFor(() => expect(saved).toEqual([
    { llmMode: 'INTERNAL', transcriptRetentionDays: 30, minutesRetentionDays: 365, version: 0 },
  ]))
  expect(await screen.findByRole('button', { name: 'Lưu' })).toBeDisabled()
  expect(screen.getByRole('radio', { name: 'LLM nội bộ' })).toBeChecked()
})

it('tăng thời gian lưu thì lưu luôn, gửi null khi chọn không tự xóa', async () => {
  const { user, saved } = await openAiTab({
    settings: { llmMode: 'EXTERNAL_API', transcriptRetentionDays: 30, minutesRetentionDays: 180, version: 3 },
  })
  const confirm = vi.spyOn(confirmer, 'ask')
  await user.click(radio('Thời gian lưu phiên âm', '365 ngày'))
  await user.click(radio('Thời gian lưu biên bản', 'Không tự xóa'))
  await user.click(screen.getByRole('button', { name: 'Lưu' }))
  await vi.waitFor(() => expect(saved).toEqual([
    { llmMode: 'EXTERNAL_API', transcriptRetentionDays: 365, minutesRetentionDays: null, version: 3 },
  ]))
  expect(confirm).not.toHaveBeenCalled()
})

it('chỉ hiện chế độ admin đã bật', async () => {
  await openAiTab({ modes: () => Response.json(ONLY_EXTERNAL) })
  expect(await screen.findByRole('radio', { name: 'LLM bên ngoài' })).toBeChecked()
  expect(screen.queryByRole('radio', { name: 'LLM nội bộ' })).not.toBeInTheDocument()
})

it('nhóm đang dùng chế độ admin vừa tắt thì vẫn thấy và giữ được chế độ đó', async () => {
  await openAiTab({
    settings: { ...DEFAULTS, llmMode: 'INTERNAL' },
    modes: () => Response.json(ONLY_EXTERNAL),
  })
  expect(await screen.findByRole('radio', { name: 'LLM nội bộ' })).toBeChecked()
  expect(screen.getByRole('radio', { name: 'LLM bên ngoài' })).toBeInTheDocument()
})

it('không tải được danh sách chế độ thì chỉ hiện chế độ đang dùng và vẫn lưu được thời gian lưu', async () => {
  let modesUp = false
  const { user, saved } = await openAiTab({
    modes: () => modesUp ? Response.json(BOTH_ENABLED) : Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 }),
  })
  // Lỗi 503 được Providers thử lại một lần trước khi báo.
  const alert = await screen.findByRole('alert', {}, { timeout: 4000 })
  expect(alert).toHaveTextContent('đang chỉ hiện chế độ nhóm đang dùng')
  expect(screen.getAllByRole('radio', { name: /^LLM / })).toHaveLength(1)
  await user.click(radio('Thời gian lưu phiên âm', '180 ngày'))
  await user.click(screen.getByRole('button', { name: 'Lưu' }))
  await vi.waitFor(() => expect(saved).toEqual([
    { llmMode: 'EXTERNAL_API', transcriptRetentionDays: 180, minutesRetentionDays: null, version: 0 },
  ]))

  modesUp = true
  await user.click(within(screen.getByRole('alert')).getByRole('button', { name: 'Tải lại' }))
  expect(await screen.findByRole('radio', { name: 'LLM nội bộ' })).toBeInTheDocument()
})

it('chế độ vừa bị admin tắt thì báo LLM_MODE_UNAVAILABLE và tải lại danh sách', async () => {
  let modes = BOTH_ENABLED
  const { user, calls } = await openAiTab({
    modes: () => Response.json(modes),
    save: () => {
      modes = ONLY_EXTERNAL
      return Response.json({ code: 'LLM_MODE_UNAVAILABLE', message: 'x' }, { status: 409 })
    },
  })
  await user.click(await screen.findByRole('radio', { name: 'LLM nội bộ' }))
  await user.click(screen.getByRole('button', { name: 'Lưu' }))
  expect(await screen.findByText('Chế độ LLM này chưa được quản trị viên bật. Hãy chọn chế độ khác.')).toBeInTheDocument()
  await vi.waitFor(() => expect(calls.filter(call => call === 'GET /api/v1/ai/llm-modes')).toHaveLength(2))
  expect(await screen.findByRole('radio', { name: 'LLM bên ngoài' })).toBeInTheDocument()
})

it('người khác vừa sửa thì tải lại cài đặt mới', async () => {
  const { user, changeOnServer } = await openAiTab({
    save: () => Response.json({ code: 'CONCURRENT_UPDATE', message: 'x' }, { status: 409 }),
  })
  await user.click(radio('Thời gian lưu phiên âm', '180 ngày'))
  changeOnServer({ ...DEFAULTS, transcriptRetentionDays: 365, version: 1 })
  await user.click(screen.getByRole('button', { name: 'Lưu' }))
  expect(await screen.findByText('Nhóm vừa thay đổi. Vui lòng thử lại.')).toBeInTheDocument()
  await vi.waitFor(() => expect(radio('Thời gian lưu phiên âm', '365 ngày')).toBeChecked())
})

it('thành viên thường chỉ xem', async () => {
  const { calls } = await openAiTab({ role: 'MEMBER' })
  expect(await screen.findByRole('radio', { name: 'LLM bên ngoài' })).toBeDisabled()
  expect(radio('Thời gian lưu phiên âm', '90 ngày')).toBeDisabled()
  expect(radio('Thời gian lưu biên bản', 'Không tự xóa')).toBeDisabled()
  expect(screen.queryByRole('button', { name: 'Lưu' })).not.toBeInTheDocument()
  expect(calls.filter(call => !call.startsWith('GET'))).toEqual([])
})
