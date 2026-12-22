import { z } from 'zod'
import { api } from '@/lib/api/client'
import { ApiError, type ErrorMessages } from '@/lib/api/errors'
import type { LlmMode } from '@/lib/api/team-settings'

// Cấu hình AI của admin (ai-service-openapi.yaml, tag Admin). Tab "Lưu trữ" của SCR-19 chỉ đổi audioRetentionDays
// (UC-ADM-04); các trường khác thuộc tab AI (UC-ADM-02), gửi lại nguyên giá trị đang lưu.

export type LlmTestResult = {
  mode: LlmMode
  ok: boolean
  latencyMs?: number | null
  errorCode?: string | null
  testedAt: string
}

export type AiSettings = {
  externalApi: { enabled: boolean; provider?: string; model?: string; apiKeyConfigured: boolean; lastTest?: LlmTestResult }
  internal: { enabled: boolean; baseUrl?: string; model?: string; lastTest?: LlmTestResult }
  stt: { model: string; installedModels: string[] }
  promptVersions: { summary: string; extraction: string; available?: string[] }
  /** 0 là xóa ngay khi job AI COMPLETED (C13). */
  audioRetentionDays: number
  updatedAt?: string
  updatedBy?: string
  version: number
}

export type UpdateAiSettings = {
  externalApi: { enabled: boolean; provider?: string; model?: string }
  internal: { enabled: boolean; baseUrl?: string; model?: string }
  stt: { model: string }
  promptVersions: { summary: string; extraction: string }
  audioRetentionDays: number
  confirmDespiteTestFailure?: boolean
  version: number
}

export const LLM_MODE_LABELS: Record<LlmMode, string> = { EXTERNAL_API: 'LLM bên ngoài', INTERNAL: 'LLM nội bộ' }

export const adminAiKeys = { settings: ['admin', 'ai', 'settings'] as const }

const settingsErrors: ErrorMessages = {
  STT_MODEL_NOT_INSTALLED: 'Model STT chưa được cài. Hãy tải lại danh sách.',
  PROMPT_VERSION_NOT_FOUND: 'Phiên bản prompt không còn khả dụng. Hãy tải lại danh sách.',
  CONCURRENT_UPDATE: 'Cấu hình AI vừa được người khác đổi. Đã tải lại bản mới, hãy sửa lại.',
  LLM_TEST_FAILED: 'Gọi thử chế độ LLM đang bật bị lỗi nên chưa lưu.',
}

/**
 * Body PUT từ cấu hình đang lưu, chỉ đổi số ngày lưu audio. Bỏ các trường chỉ đọc (`apiKeyConfigured`, `lastTest`,
 * `installedModels`, `available`); trường không có giữ nguyên là không có.
 */
export function withAudioRetention(saved: AiSettings, audioRetentionDays: number,
  confirmDespiteTestFailure = false): UpdateAiSettings {
  const { externalApi, internal, stt, promptVersions } = saved
  return {
    externalApi: { enabled: externalApi.enabled, provider: externalApi.provider, model: externalApi.model },
    internal: { enabled: internal.enabled, baseUrl: internal.baseUrl, model: internal.model },
    stt: { model: stt.model },
    promptVersions: { summary: promptVersions.summary, extraction: promptVersions.extraction },
    audioRetentionDays,
    ...(confirmDespiteTestFailure ? { confirmDespiteTestFailure } : {}),
    version: saved.version,
  }
}

const testResults = z.array(z.object({ mode: z.enum(['EXTERNAL_API', 'INTERNAL']), ok: z.boolean(), errorCode: z.string().nullish() }))

/** Các lần gọi thử bị lỗi đi kèm 409 LLM_TEST_FAILED; null với lỗi khác. Body sai dạng thì trả mảng rỗng. */
export function failedLlmTests(error: unknown): { mode: LlmMode; errorCode?: string | null }[] | null {
  if (!(error instanceof ApiError) || error.code !== 'LLM_TEST_FAILED') return null
  const parsed = testResults.safeParse(error.body?.testResults)
  return parsed.success ? parsed.data.filter(result => !result.ok) : []
}

export const adminAiApi = {
  test: (mode: LlmMode) => api<LlmTestResult>('/admin/ai/settings/test', { method: 'POST', body: { mode } }),
  modeCounts: async () => {
    const stats = await api<{ llmModeCounts?: Record<LlmMode, number> }>('/admin/teams/stats')
    return stats.llmModeCounts
  },
  settings: () => api<AiSettings>('/admin/ai/settings'),
  /** ai-service gọi thử mọi chế độ LLM đang bật trước khi lưu, kể cả khi chỉ đổi số ngày lưu audio. */
  saveSettings: (body: UpdateAiSettings) =>
    api<AiSettings>('/admin/ai/settings', { method: 'PUT', body, errorMessages: settingsErrors }),
}
