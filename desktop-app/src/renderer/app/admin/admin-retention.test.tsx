import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Providers } from '@/app/providers'
import { routes } from '@/app/routes'
import { confirmer } from '@/lib/confirmer'
import type { AiSettings } from '@/lib/api/admin-ai'
import type { FocusSettings, LevelThresholds } from '@/lib/api/admin-focus'
import { session } from '@/lib/auth/session'
import { signInAs, TEST_USERS } from '@/test/users'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
  session.setAnonymous()
})

const signals = (nudge: number, warn: number, idleNudge: number, idleWarn: number) => ({
  S1_OFF_MEETING_APP: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S2_ABSENT: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S3_NOT_LOOKING: { nudgeAfterSeconds: nudge, warnAfterSeconds: warn },
  S4_IDLE_SILENT: { nudgeAfterSeconds: idleNudge, warnAfterSeconds: idleWarn },
})

const V14: LevelThresholds = {
  LIGHT: signals(120, 240, 600, 600),
  MEDIUM: signals(60, 120, 300, 300),
  STRICT: signals(30, 60, 150, 150),
}

const FOCUS: FocusSettings = { levels: V14, disputeWindowDays: 9, reviewWindowDays: 4, version: 3 }

const TESTED_AT = '2026-12-20T08:00:00Z'

/** Theo AiSettings của ai-service-openapi.yaml, gồm cả trường chỉ đọc. */
const AI: AiSettings = {
  externalApi: {
    enabled: true, provider: 'anthropic', model: 'model-a', apiKeyConfigured: true,
    lastTest: { mode: 'EXTERNAL_API', ok: true, latencyMs: 800, errorCode: null, testedAt: TESTED_AT },
  },
  internal: { enabled: true, baseUrl: 'http://llm.internal:8000', model: 'model-b' },
  stt: { model: 'large-v3', installedModels: ['small', 'large-v3'] },
  promptVersions: { summary: 'summary-v1', extraction: 'extraction-v1', available: ['summary-v1', 'extraction-v1'] },
  audioRetentionDays: 7,
  updatedAt: TESTED_AT,
  updatedBy: '00000000-0000-4000-8000-0000000000ad',
  version: 5,
}

/** Body PUT đúng UpdateAiSettingsRequest: không còn trường chỉ đọc. */
const aiBody = (audioRetentionDays: number) => ({
  externalApi: { enabled: true, provider: 'anthropic', model: 'model-a' },
  internal: { enabled: true, baseUrl: 'http://llm.internal:8000', model: 'model-b' },
  stt: { model: 'large-v3' },
  promptVersions: { summary: 'summary-v1', extraction: 'extraction-v1' },
  audioRetentionDays,
  version: 5,
})

type Handler = (body: unknown) => Response | undefined

/** ai-service và focus-service theo OpenAPI, tag Admin. `override` trả Response thì dùng thay cách xử lý mặc định. */
async function openRetention({ override = {} as Record<string, Handler> } = {}) {
  const user = userEvent.setup()
  const calls: { method: string; path: string; body?: unknown }[] = []
  let ai = AI
  let focus = FOCUS
  vi.stubEnv('VITE_API_BASE_URL', 'http://gateway.test')
  vi.stubGlobal('fetch', async (url: URL, opts: RequestInit) => {
    const method = opts.method ?? 'GET'
    const path = url.pathname
    const body: unknown = opts.body ? JSON.parse(String(opts.body)) : undefined
    calls.push({ method, path, body })
    const custom = override[method + ' ' + path]?.(body)
    if (custom) return custom
    if (path === '/api/v1/admin/ai/settings') {
      if (method === 'PUT') {
        const { audioRetentionDays } = body as { audioRetentionDays: number }
        ai = { ...ai, audioRetentionDays, version: ai.version + 1 }
      }
      return Response.json(ai)
    }
    if (path === '/api/v1/admin/focus/settings') {
      if (method === 'PUT') focus = { ...(body as FocusSettings), version: focus.version + 1 }
      return Response.json(focus)
    }
    if (path === '/api/v1/admin/focus/app-catalog/items') return Response.json({ catalogVersion: 1, items: [] })
    if (path.startsWith('/api/v1/teams')) return Response.json({ content: [], page: { size: 20, number: 0, totalElements: 0, totalPages: 0 } })
    throw new Error('Yêu cầu ngoài hợp đồng: ' + method + ' ' + path)
  })
  signInAs(TEST_USERS.admin)
  const router = createMemoryRouter(routes, { initialEntries: ['/admin'] })
  render(<Providers><RouterProvider router={router} /></Providers>)
  await user.click(await screen.findByRole('tab', { name: 'Lưu trữ' }))
  return {
    user, calls,
    puts: (path: string) => calls.filter(call => call.method === 'PUT' && call.path === '/api/v1/admin/' + path),
    /** Admin khác vừa lưu trên server. */
    changeAiOnServer: (next: AiSettings) => { ai = next },
    changeFocusOnServer: (next: FocusSettings) => { focus = next },
  }
}

const block = (name: string) => screen.getByRole('region', { name })
const audioDays = () => screen.findByRole('spinbutton', { name: 'Số ngày giữ audio (ngày)' })
const disputeDays = () => screen.findByRole('spinbutton', { name: 'Hạn giải trình (ngày)' })
const reviewDays = () => screen.findByRole('spinbutton', { name: 'Hạn chủ trì xử lý giải trình (ngày)' })

async function retype(user: ReturnType<typeof userEvent.setup>, input: HTMLElement, value: string) {
  await user.clear(input)
  if (value) await user.type(input, value)
}

describe('tab Lưu trữ', () => {
  it('hiện giá trị đang lưu của cả hai service và ghi chú về phiên âm, biên bản', async () => {
    await openRetention()
    expect(await audioDays()).toHaveValue(7)
    expect(await disputeDays()).toHaveValue(9)
    expect(await reviewDays()).toHaveValue(4)
    expect(screen.getByText('Dữ liệu giám sát từng người bị xóa sau khoảng 13 ngày kể từ khi cuộc họp kết thúc.'))
      .toBeInTheDocument()
    expect(screen.getByText(/Thời gian lưu phiên âm và biên bản do trưởng nhóm chọn/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Lưu hạn giải trình' })).toBeDisabled()
  })
})

describe('thời gian lưu audio', () => {
  it('tăng số ngày thì lưu ngay, gửi lại nguyên cấu hình AI và bỏ trường chỉ đọc', async () => {
    const { user, puts } = await openRetention()
    const confirm = vi.spyOn(confirmer, 'ask')
    await retype(user, await audioDays(), '10')
    expect(screen.getByText('Chưa lưu')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    expect(await screen.findByText('Đã lưu. Audio được giữ 10 ngày.')).toBeInTheDocument()
    expect(confirm).not.toHaveBeenCalled()
    expect(puts('ai/settings').map(call => call.body)).toEqual([aiBody(10)])
    expect(await audioDays()).toHaveValue(10)
    expect(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' })).toBeDisabled()
  })

  it('giảm số ngày thì hỏi lại, hủy thì không gửi; về 0 thì báo audio bị xóa ngay', async () => {
    const { user, puts } = await openRetention()
    const confirm = vi.spyOn(confirmer, 'ask').mockResolvedValueOnce(false).mockResolvedValueOnce(true)
    await retype(user, await audioDays(), '3')
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    expect(confirm).toHaveBeenLastCalledWith(expect.stringContaining('Audio cũ hơn 3 ngày sẽ bị xóa ở lần dọn dẹp kế tiếp'), expect.anything())
    expect(puts('ai/settings')).toHaveLength(0)

    await retype(user, await audioDays(), '0')
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    expect(confirm).toHaveBeenLastCalledWith(expect.stringContaining('cuộc họp sau bị xóa audio ngay khi AI xử lý xong'), expect.anything())
    expect(await screen.findByText('Đã lưu. Audio bị xóa ngay khi AI xử lý xong cuộc họp.')).toBeInTheDocument()
    expect(puts('ai/settings').map(call => call.body)).toEqual([aiBody(0)])
  })

  it('ngoài 0 đến 30 ngày hoặc để trống thì báo lỗi dưới ô, không gửi; Hoàn tác trả lại giá trị đang lưu', async () => {
    const { user, puts } = await openRetention()
    const input = await audioDays()
    for (const value of ['31', '', '2.5']) {
      await retype(user, input, value)
      await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
      expect(await within(block('Âm thanh cuộc họp')).findByText('Nhập số ngày từ 0 đến 30.')).toBeInTheDocument()
      expect(input).toHaveAttribute('aria-invalid', 'true')
    }
    expect(puts('ai/settings')).toHaveLength(0)
    await user.click(within(block('Âm thanh cuộc họp')).getByRole('button', { name: 'Hoàn tác' }))
    expect(await audioDays()).toHaveValue(7)
    expect(screen.queryByText('Nhập số ngày từ 0 đến 30.')).not.toBeInTheDocument()
  })

  it('gọi thử LLM lỗi thì nói rõ chế độ lỗi, "Vẫn lưu" gửi lại với confirmDespiteTestFailure', async () => {
    let tested = false
    const { user, puts } = await openRetention({
      override: {
        'PUT /api/v1/admin/ai/settings': () => {
          if (tested) return undefined
          tested = true
          return Response.json({
            code: 'LLM_TEST_FAILED', message: 'LLM test failed', timestamp: TESTED_AT, path: '/api/v1/admin/ai/settings',
            testResults: [
              { mode: 'EXTERNAL_API', ok: false, latencyMs: null, errorCode: 'TIMEOUT', testedAt: TESTED_AT },
              { mode: 'INTERNAL', ok: true, latencyMs: 300, errorCode: null, testedAt: TESTED_AT },
            ],
          }, { status: 409 })
        },
      },
    })
    await retype(user, await audioDays(), '14')
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    const alert = await within(block('Âm thanh cuộc họp')).findByRole('alert')
    expect(alert).toHaveTextContent('Chưa lưu vì gọi thử LLM bên ngoài (TIMEOUT) bị lỗi.')
    expect(alert).not.toHaveTextContent('LLM nội bộ')
    // Lỗi đã hiện ngay trong khối, không thêm toast lỗi.
    expect(screen.queryByText('Gọi thử chế độ LLM đang bật bị lỗi nên chưa lưu.')).not.toBeInTheDocument()

    await user.click(within(alert).getByRole('button', { name: 'Vẫn lưu' }))
    expect(await screen.findByText('Đã lưu. Audio được giữ 14 ngày.')).toBeInTheDocument()
    expect(puts('ai/settings').map(call => call.body)).toEqual([aiBody(14), { ...aiBody(14), confirmDespiteTestFailure: true }])
    expect(screen.queryByRole('button', { name: 'Vẫn lưu' })).not.toBeInTheDocument()
  })

  it('sửa ô sau khi gọi thử lỗi thì ẩn lựa chọn "Vẫn lưu" của số cũ', async () => {
    const { user } = await openRetention({
      override: {
        'PUT /api/v1/admin/ai/settings': () => Response.json({ code: 'LLM_TEST_FAILED', testResults: [] }, { status: 409 }),
      },
    })
    const input = await audioDays()
    await retype(user, input, '14')
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    expect(await screen.findByText(/Chưa lưu vì gọi thử chế độ LLM đang bật bị lỗi/)).toBeInTheDocument()
    await user.type(input, '0')
    expect(screen.queryByRole('button', { name: 'Vẫn lưu' })).not.toBeInTheDocument()
  })

  it('admin khác vừa lưu thì tải lại bản mới; lỗi theo trường hiện dưới ô', async () => {
    let attempt = 0
    const { user, changeAiOnServer } = await openRetention({
      override: {
        'PUT /api/v1/admin/ai/settings': () => {
          attempt += 1
          if (attempt === 1) return Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 })
          if (attempt === 2) {
            return Response.json({
              code: 'VALIDATION_ERROR', fieldErrors: [{ field: 'audioRetentionDays', code: 'MAX', message: 'must be <= 30' }],
            }, { status: 400 })
          }
          return undefined
        },
      },
    })
    changeAiOnServer({ ...AI, audioRetentionDays: 20, version: 6 })
    await retype(user, await audioDays(), '10')
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    expect(await screen.findByText('Cấu hình AI vừa được người khác đổi. Đã tải lại bản mới, hãy sửa lại.')).toBeInTheDocument()
    await waitFor(async () => expect(await audioDays()).toHaveValue(20))

    await retype(user, await audioDays(), '25')
    await user.click(screen.getByRole('button', { name: 'Lưu thời gian lưu audio' }))
    expect(await within(block('Âm thanh cuộc họp')).findByText('Giá trị không hợp lệ.')).toBeInTheDocument()
  })

  it('ai-service không trả lời thì chỉ khối audio báo lỗi, khối giải trình vẫn lưu được', async () => {
    let aiUp = false
    const { user, puts } = await openRetention({
      override: {
        'GET /api/v1/admin/ai/settings': () =>
          (aiUp ? undefined : Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })),
      },
    })
    const alert = await within(block('Âm thanh cuộc họp')).findByRole('alert', {}, { timeout: 4000 })
    expect(alert).toHaveTextContent('Không tải được thời gian lưu audio.')

    await retype(user, await disputeDays(), '10')
    await retype(user, await reviewDays(), '5')
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    expect(await screen.findByText('Đã lưu. Hạn mới áp dụng cho cuộc họp kết thúc sau lúc lưu.')).toBeInTheDocument()
    expect(puts('focus/settings').map(call => call.body))
      .toEqual([{ levels: V14, disputeWindowDays: 10, reviewWindowDays: 5, version: 3 }])

    aiUp = true
    await user.click(within(alert).getByRole('button', { name: 'Thử lại' }))
    expect(await audioDays()).toHaveValue(7)
  })
})

describe('hạn giải trình', () => {
  it('rút ngắn thì hỏi lại, nêu đúng hạn bị rút và nói báo cáo đã có giữ hạn cũ', async () => {
    const { user, puts } = await openRetention()
    const confirm = vi.spyOn(confirmer, 'ask').mockResolvedValueOnce(false).mockResolvedValueOnce(true)
    await retype(user, await disputeDays(), '5')
    expect(screen.getByText('Dữ liệu giám sát từng người bị xóa sau khoảng 9 ngày kể từ khi cuộc họp kết thúc.'))
      .toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    const asked = String(confirm.mock.lastCall?.[0])
    expect(asked).toContain('người tham gia chỉ còn 5 ngày để giải trình')
    expect(asked).not.toContain('chủ trì chỉ còn')
    expect(asked).toContain('Báo cáo đã có giữ hạn cũ')
    expect(puts('focus/settings')).toHaveLength(0)

    await retype(user, await reviewDays(), '3')
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    expect(confirm).toHaveBeenLastCalledWith(expect.stringContaining(
      'người tham gia chỉ còn 5 ngày để giải trình và chủ trì chỉ còn 3 ngày để xử lý giải trình'), expect.anything())
    expect(await screen.findByText('Đã lưu. Hạn mới áp dụng cho cuộc họp kết thúc sau lúc lưu.')).toBeInTheDocument()
    expect(puts('focus/settings').map(call => call.body))
      .toEqual([{ levels: V14, disputeWindowDays: 5, reviewWindowDays: 3, version: 3 }])
  })

  it('ngoài 3 đến 14 ngày thì báo lỗi dưới đúng ô và không gửi', async () => {
    const { user, puts } = await openRetention()
    await retype(user, await disputeDays(), '2')
    await retype(user, await reviewDays(), '15')
    expect(screen.queryByText(/Dữ liệu giám sát từng người bị xóa sau khoảng/)).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    expect(await within(block('Giải trình cảnh báo tập trung')).findAllByText('Nhập số ngày từ 3 đến 14.')).toHaveLength(2)
    expect(await disputeDays()).toHaveAttribute('aria-invalid', 'true')
    expect(await reviewDays()).toHaveAttribute('aria-invalid', 'true')
    expect(puts('focus/settings')).toHaveLength(0)
  })

  it('lỗi theo trường của server hiện dưới đúng ô; Hoàn tác trả lại hạn đang lưu', async () => {
    const { user } = await openRetention({
      override: {
        'PUT /api/v1/admin/focus/settings': () => Response.json({
          code: 'VALIDATION_ERROR', fieldErrors: [{ field: 'reviewWindowDays', code: 'MAX', message: 'must be <= 14' }],
        }, { status: 400 }),
      },
    })
    await retype(user, await disputeDays(), '10')
    await retype(user, await reviewDays(), '6')
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    expect(await within(block('Giải trình cảnh báo tập trung')).findByText('Giá trị không hợp lệ.')).toBeInTheDocument()
    expect(await reviewDays()).toHaveAttribute('aria-invalid', 'true')
    expect(await disputeDays()).not.toHaveAttribute('aria-invalid')

    await user.click(within(block('Giải trình cảnh báo tập trung')).getByRole('button', { name: 'Hoàn tác' }))
    expect(await disputeDays()).toHaveValue(9)
    expect(await reviewDays()).toHaveValue(4)
    expect(screen.getByRole('button', { name: 'Lưu hạn giải trình' })).toBeDisabled()
  })

  it('admin khác vừa lưu thì tải lại bản mới để sửa lại', async () => {
    const { user, changeFocusOnServer } = await openRetention({
      override: { 'PUT /api/v1/admin/focus/settings': () => Response.json({ code: 'CONCURRENT_UPDATE' }, { status: 409 }) },
    })
    changeFocusOnServer({ ...FOCUS, disputeWindowDays: 12, version: 4 })
    await retype(user, await disputeDays(), '10')
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    expect(await screen.findByText('Cấu hình vừa được người khác đổi. Đã tải lại bản mới, hãy sửa lại.')).toBeInTheDocument()
    await waitFor(async () => expect(await disputeDays()).toHaveValue(12))
  })

  it('lưu hạn xong thì tab Giám sát lưu ngưỡng kèm hạn mới và version mới', async () => {
    const { user, puts } = await openRetention()
    await retype(user, await disputeDays(), '10')
    await user.click(screen.getByRole('button', { name: 'Lưu hạn giải trình' }))
    expect(await screen.findByText('Đã lưu. Hạn mới áp dụng cho cuộc họp kết thúc sau lúc lưu.')).toBeInTheDocument()

    await user.click(screen.getByRole('tab', { name: 'Giám sát' }))
    const nudge = await screen.findByRole('spinbutton', { name: 'Mức Nhẹ, Dùng ứng dụng ngoài cuộc họp: nhắc sau (giây)' })
    await retype(user, nudge, '130')
    await user.click(screen.getByRole('button', { name: 'Lưu ngưỡng' }))
    expect(await screen.findByText('Đã lưu. Ngưỡng mới áp dụng cho cuộc họp bắt đầu sau lúc lưu.')).toBeInTheDocument()
    const bodies = puts('focus/settings').map(call => call.body as FocusSettings)
    expect(bodies).toHaveLength(2)
    expect(bodies[1]).toMatchObject({ disputeWindowDays: 10, reviewWindowDays: 4, version: 4 })
    expect(bodies[1]?.levels.LIGHT.S1_OFF_MEETING_APP.nudgeAfterSeconds).toBe(130)
  })
})
