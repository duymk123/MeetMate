import { z } from 'zod'

// Schema Zod của form (quy tắc trong AGENTS.md). Server vẫn kiểm lại.

/** Đếm ký tự như server: một emoji là một ký tự, không phải hai. */
const characters = (value: string) => [...value].length

export const transcriptSearchSchema = z.object({
  q: z.string().trim().normalize().refine(q => characters(q) >= 2 && characters(q) <= 100,
    'Nhập từ 2 đến 100 ký tự.'),
})

export const transcriptEditSchema = z.object({
  text: z.string().trim().refine(value => characters(value) >= 1 && characters(value) <= 5000,
    'Nội dung cần từ 1 đến 5000 ký tự.').optional(),
  speaker: z.string().min(1, 'Chọn người tham gia hoặc khách.'),
  guestName: z.string().trim(),
}).refine(({ speaker, guestName }) => speaker !== 'guest' ||
  (characters(guestName) >= 2 && characters(guestName) <= 50),
  { path: ['guestName'], message: 'Tên khách cần từ 2 đến 50 ký tự.' })
export type TranscriptEditValues = z.infer<typeof transcriptEditSchema>

/** UC-FOCUS-07 bước 1. */
export const disputeSchema = z.object({
  reason: z.string().trim().refine(
    (value) => characters(value) >= 10 && characters(value) <= 1000, 'Lý do cần từ 10 đến 1000 ký tự.'),
})
export type DisputeValues = z.infer<typeof disputeSchema>

/** UC-FOCUS-08 bước 2. Phản hồi có thể để trống. */
export const disputeResolutionSchema = z.object({
  decision: z.enum(['UPHOLD', 'DISMISS'], 'Chọn giữ hoặc bỏ cảnh báo.'),
  response: z.string().trim().refine((value) => characters(value) <= 500, 'Phản hồi dài tối đa 500 ký tự.'),
})
export type DisputeResolutionValues = z.infer<typeof disputeResolutionSchema>

/** Khoảng số ngày của UC-ADM-04 (C13). */
export const AUDIO_RETENTION_DAYS = { min: 0, max: 30 } as const
export const DISPUTE_WINDOW_DAYS = { min: 3, max: 14 } as const

/** Ô số ngày giữ dạng chữ: ô trống hay số lẻ báo lỗi chứ không thành 0. Đổi sang số lúc gửi. */
const wholeDays = ({ min, max }: { min: number; max: number }) => z.string().trim().refine(
  (value) => /^\d{1,2}$/.test(value) && Number(value) >= min && Number(value) <= max,
  `Nhập số ngày từ ${min} đến ${max}.`)

/** UC-ADM-04, phần audio của ai-service. */
export const audioRetentionSchema = z.object({ audioRetentionDays: wholeDays(AUDIO_RETENTION_DAYS) })
export type AudioRetentionValues = z.infer<typeof audioRetentionSchema>

/** UC-ADM-04, hai hạn giải trình của focus-service. */
export const disputeWindowsSchema = z.object({
  disputeWindowDays: wholeDays(DISPUTE_WINDOW_DAYS),
  reviewWindowDays: wholeDays(DISPUTE_WINDOW_DAYS),
})
export type DisputeWindowsValues = z.infer<typeof disputeWindowsSchema>

// SCR-19. Khóa API do môi trường của ai-service cung cấp.
export const aiSettingsSchema = z.object({
  externalEnabled: z.boolean(),
  provider: z.string().trim().max(30),
  externalModel: z.string().trim().max(100, 'Tên model tối đa 100 ký tự.'),
  internalEnabled: z.boolean(),
  baseUrl: z.string().trim().max(300, 'Địa chỉ tối đa 300 ký tự.'),
  internalModel: z.string().trim().max(100, 'Tên model tối đa 100 ký tự.'),
  sttModel: z.string().min(1, 'Chọn model STT đã cài.'),
  summary: z.string().min(1, 'Chọn phiên bản prompt tóm tắt.'),
  extraction: z.string().min(1, 'Chọn phiên bản prompt trích xuất.'),
}).superRefine((values, ctx) => {
  const issue = (field: keyof typeof values, message: string) =>
    ctx.addIssue({ code: 'custom', path: [field], message })
  if (values.externalEnabled) {
    if (!values.provider) issue('provider', 'Chọn nhà cung cấp.')
    if (!values.externalModel) issue('externalModel', 'Nhập tên model bên ngoài.')
  }
  if (values.internalEnabled && !values.internalModel) issue('internalModel', 'Nhập tên model nội bộ.')
  if (values.internalEnabled || values.baseUrl) {
    try {
      const url = new URL(values.baseUrl)
      if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash) {
        throw new Error()
      }
    } catch {
      issue('baseUrl', 'Nhập địa chỉ HTTP hoặc HTTPS, không kèm khóa, mật khẩu hoặc tham số.')
    }
  }
})
export type AiSettingsValues = z.infer<typeof aiSettingsSchema>
