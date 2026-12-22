import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { AiSettingsPanel } from '@/components/features/admin/ai-settings-panel'
import type { AiSettings, UpdateAiSettings } from '@/lib/api/admin-ai'
import { DEV_USERS } from '@/lib/auth/dev-users'
import { session } from '@/lib/auth/session'

const initial: AiSettings = {
  externalApi: { enabled: true, apiKeyConfigured: true, provider: 'groq', model: 'ext' },
  internal: { enabled: true, baseUrl: 'http://llm.test/v1', model: 'local' },
  stt: { model: 'small', installedModels: ['small', 'tiny'] },
  promptVersions: { summary: 'summary-v1', extraction: 'extraction-v1',
    available: ['summary-v1', 'extraction-v1', 'summary-v2'] },
  audioRetentionDays: 12, version: 2,
}

afterEach(() => {
  session.setAnonymous()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

async function setup(options: { routed?: boolean; conflict?: boolean; failed?: boolean; unavailable?: boolean } = {}) {
  const user = userEvent.setup()
  const tests: unknown[] = []
  const puts: UpdateAiSettings[] = []
  let current = initial
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, init: RequestInit) => {
    if (url.pathname === '/api/v1/admin/teams/stats') {
      return Response.json(options.unavailable ? {} : { llmModeCounts: { EXTERNAL_API: 4, INTERNAL: 0 } })
    }
    if (url.pathname === '/api/v1/admin/ai/settings/test') {
      tests.push(JSON.parse(String(init.body)))
      return Response.json({ mode: 'INTERNAL', ok: true, latencyMs: 62, testedAt: new Date().toISOString() })
    }
    if (url.pathname === '/api/v1/admin/ai/settings') {
      if (init.method !== 'PUT') return Response.json(current)
      const body: UpdateAiSettings = JSON.parse(String(init.body))
      puts.push(body)
      if (options.conflict) {
        current = { ...initial, version: 3, internal: { ...initial.internal, model: 'updated' } }
        return Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 })
      }
      if (options.failed && !body.confirmDespiteTestFailure) {
        return Response.json({ code: 'LLM_TEST_FAILED', testResults: [
          { mode: 'INTERNAL', ok: false, errorCode: 'TIMEOUT' },
        ] }, { status: 409 })
      }
      current = { ...initial, ...body, version: body.version + 1,
        externalApi: { ...body.externalApi, apiKeyConfigured: true },
        stt: { ...initial.stt, ...body.stt } }
      return Response.json(current)
    }
    if (url.pathname.endsWith('/app-catalog/items')) return Response.json({ catalogVersion: 1, items: [] })
    if (url.pathname.startsWith('/api/v1/teams')) return Response.json({ content: [], page: { totalElements: 0 } })
    return Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })
  })
  session.setAuthenticated(DEV_USERS.admin)
  if (options.routed) {
    const router = createMemoryRouter(routes, { initialEntries: ['/admin'] })
    render(<Providers><RouterProvider router={router} /></Providers>)
    await user.click(await screen.findByRole('tab', { name: 'AI' }))
  } else render(<Providers><AiSettingsPanel /></Providers>)
  const save = await screen.findByRole('button', { name: 'Lưu cấu hình AI' })
  return { user, tests, puts, save }
}

it('SCR-19 gọi thử cấu hình đã lưu mà không gửi khóa và không ghi cấu hình', async () => {
  const { user, save, tests, puts } = await setup({ routed: true })
  expect(save).toBeDisabled()
  expect(screen.getByText('Đã cấu hình khóa API')).toBeInTheDocument()
  await user.click(screen.getByRole('button', { name: 'Gọi thử LLM nội bộ' }))
  await screen.findByText(/62 ms/)
  expect(tests).toEqual([{ mode: 'INTERNAL' }])
  expect(puts).toEqual([])
})

it('chỉ gửi trường cho phép, giữ thời hạn audio và version', async () => {
  const { user, puts, save } = await setup()
  await user.selectOptions(screen.getByLabelText('Model phiên âm (STT)'), 'tiny')
  await user.selectOptions(screen.getByLabelText('Prompt tóm tắt'), 'summary-v2')
  await user.click(save)
  await waitFor(() => expect(puts).toHaveLength(1))
  expect(puts[0]).toEqual({
    version: 2, audioRetentionDays: 12, stt: { model: 'tiny' },
    promptVersions: { summary: 'summary-v2', extraction: 'extraction-v1' },
    externalApi: { enabled: true, provider: 'groq', model: 'ext' }, internal: initial.internal,
  })
})

it('cảnh báo số nhóm, cho hủy rồi xác nhận tắt', async () => {
  const { user, puts, save } = await setup()
  await user.click(screen.getByLabelText('LLM bên ngoài'))
  await user.click(save)
  await screen.findByText(/4 nhóm đang dùng LLM bên ngoài/)
  await user.click(screen.getByText('Hủy'))
  expect(puts).toHaveLength(0)
  await user.click(screen.getByRole('button', { name: 'Lưu cấu hình AI' }))
  await user.click(await screen.findByText('Xác nhận tắt'))
  await waitFor(() => expect(puts[0]?.externalApi.enabled).toBe(false))
})

it('không cần xác nhận khi chưa có nhóm dùng chế độ sắp tắt', async () => {
  const { user, puts, save } = await setup()
  await user.click(screen.getByLabelText('LLM nội bộ'))
  await user.click(save)
  await waitFor(() => expect(puts[0]?.internal.enabled).toBe(false))
})

it('không đoán số nhóm khi hợp đồng thống kê chưa được cập nhật', async () => {
  const { user, puts, save } = await setup({ unavailable: true })
  await user.click(screen.getByLabelText('LLM bên ngoài'))
  await user.click(save)
  await screen.findByText(/Chưa lấy được số nhóm/)
  expect(puts).toHaveLength(0)
})

it('LLM lỗi chỉ được lưu khi xác nhận lại đúng cấu hình', async () => {
  const { user, puts, save } = await setup({ failed: true })
  await user.type(screen.getByLabelText('Model nội bộ'), '-b')
  await user.click(save)
  await screen.findByText(/TIMEOUT/)
  expect(puts).toHaveLength(1)
  expect(puts[0]).not.toHaveProperty('confirmDespiteTestFailure')
  await user.click(screen.getByText('Vẫn lưu'))
  await waitFor(() => expect(puts[1]).toEqual({ ...puts[0], confirmDespiteTestFailure: true }))
})

it('xung đột phiên bản tải lại cấu hình mới', async () => {
  const { user, save } = await setup({ conflict: true })
  await user.type(screen.getByLabelText('Model nội bộ'), '-b')
  await user.click(save)
  await screen.findByDisplayValue('updated')
})

it('chặn thông tin xác thực trong địa chỉ model', async () => {
  const { user, save, puts } = await setup()
  const input = screen.getByLabelText('Địa chỉ máy chủ nội bộ')
  await user.clear(input)
  await user.type(input, 'http://u:pass@host/v1')
  await user.click(save)
  await screen.findByText(/không kèm khóa/)
  expect(puts).toHaveLength(0)
})
