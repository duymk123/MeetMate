import { z } from 'zod'

// Schema Zod của form (quy tắc trong AGENTS.md). Server vẫn kiểm lại.

/** Đếm ký tự như server: một emoji là một ký tự, không phải hai. */
const characters = (value: string) => [...value].length

export const transcriptSearchSchema = z.object({
  q: z.string().trim().normalize().refine(q => characters(q) >= 2 && characters(q) <= 100,
    'Nhập từ 2 đến 100 ký tự.'),
})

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
