import { z } from 'zod'
import { api } from './client'

export const periods = ['7d', '30d', '90d'] as const
export type StatsPeriod = typeof periods[number]
const period = z.enum(periods)
const count = z.int().nonnegative()

// Chỉ giữ số liệu dùng trên SCR-19. Thiếu trường hoặc sai kỳ thì báo lỗi riêng cho ô đó.
const schemas = {
  users: z.object({ period, totalUsers: count, newUsers: count, disabledUsers: count }),
  teams: z.object({ period, totalTeams: count, newTeams: count, averageMembers: z.number().nonnegative() }),
  tasks: z.object({ period, tasksCreated: count, tasksFromAi: count, completionRate: z.number().min(0).max(1) }),
  meetings: z.object({
    period, meetingsHeld: count, totalMinutes: count, minutesPublished: count,
    byStatus: z.object({ SCHEDULED: count, LIVE: count, PAUSED: count, ENDED: count, CANCELLED: count }),
  }),
  ai: z.object({
    period, audioHoursTranscribed: z.number().nonnegative(), jobsCompleted: count, jobsFailed: count,
    failuresByReason: z.record(z.string(), count).optional(),
    jobsByLlmMode: z.record(z.string(), count).optional(),
  }),
}

export type StatsResource = keyof typeof schemas
export type Stats<K extends StatsResource> = z.infer<typeof schemas[K]>

export async function getAdminStats<K extends StatsResource>(
  resource: K, selected: StatsPeriod, signal: AbortSignal,
): Promise<Stats<K>> {
  const response = await api<unknown>('/admin/' + resource + '/stats', {
    query: { period: selected },
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  })
  const result = schemas[resource].parse(response)
  if (result.period !== selected) throw new Error('Kỳ thống kê không khớp.')
  return result as Stats<K>
}
