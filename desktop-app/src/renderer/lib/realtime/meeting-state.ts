import { z } from 'zod'

/** MeetingStateMessage trên `/topic/meetings/{id}/state` (OpenAPI notification-service), phần renderer cần. */
const meetingStateSchema = z.looseObject({
  meetingId: z.string(),
  kind: z.string(),
  status: z.string().nullish(),
  /** Với PARTICIPANT_*. */
  userId: z.string().nullish(),
  /** Mốc PAUSED, LIVE tính từ `startedAt` của cuộc họp. */
  offsetMs: z.number().nullish(),
})
export type MeetingStateMessage = z.infer<typeof meetingStateSchema>

export const meetingStateTopic = (meetingId: string): string => `/topic/meetings/${meetingId}/state`

/** `null` khi payload sai dạng hoặc của cuộc họp khác. */
export function parseMeetingState(payload: unknown, meetingId: string): MeetingStateMessage | null {
  const parsed = meetingStateSchema.safeParse(payload)
  return parsed.success && parsed.data.meetingId === meetingId ? parsed.data : null
}
