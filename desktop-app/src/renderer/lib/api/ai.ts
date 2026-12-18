import { api } from './client'
import type { ErrorMessages } from './errors'
import type { LlmMode } from './team-settings'

/** LlmModeAvailability của ai-service. healthy là kết quả gọi thử gần nhất, không quyết định việc chọn. */
export type LlmModeAvailability = { mode: LlmMode; enabled: boolean; healthy: boolean }

const unavailable = 'Không tải được danh sách chế độ LLM. Vui lòng thử lại.'
const aiErrors: ErrorMessages = {
  NETWORK_ERROR: unavailable,
  SERVICE_UNAVAILABLE: unavailable,
  GATEWAY_TIMEOUT: unavailable,
  INTERNAL_ERROR: unavailable,
}

export const aiApi = {
  /** Chế độ LLM admin đang bật, cho form cài đặt nhóm (UC-TEAM-07). */
  llmModes: () => api<LlmModeAvailability[]>('/ai/llm-modes', { errorMessages: aiErrors }),
}
