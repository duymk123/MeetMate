import type { MinutesContent, MinutesPoint } from '@/lib/api/minutes'
import { session } from '@/lib/auth/session'

// Bản biên bản đang sửa. Mỗi ý có `key` riêng để thêm, xóa, đổi chỗ mà ô nhập không mất con trỏ.
// Nháp chỉ giữ trong bộ nhớ, không ghi ra đĩa (desktop.md: không lưu biên bản ra đĩa): chuyển màn hình thì còn,
// tắt app hoặc đăng xuất thì mất.

export type DraftItem = MinutesPoint & { key: string; mentionedUserIds?: string[] }
export type DraftTopic = { key: string; title: string; evidence?: string[]; points: DraftItem[] }
export type Draft = { overview: string; topics: DraftTopic[]; decisions: DraftItem[]; openIssues: DraftItem[] }
export type SavedDraft = { base: number | null; draft: Draft }

export const LIMITS = { overview: 1000, title: 200, text: 1000, items: 50, points: 30 } as const

let sequence = 0
export const nextKey = () => 'item-' + ++sequence
export const newItem = (): DraftItem => ({ key: nextKey(), text: '' })
export const newTopic = (): DraftTopic => ({ key: nextKey(), title: '', points: [newItem()] })

export function toDraft(content?: MinutesContent | null): Draft {
  return {
    overview: content?.overview ?? '',
    topics: (content?.topics ?? []).map((topic) => ({
      ...topic, key: nextKey(), points: topic.points.map((point) => ({ ...point, key: nextKey() })),
    })),
    decisions: (content?.decisions ?? []).map((item) => ({ ...item, key: nextKey() })),
    openIssues: (content?.openIssues ?? []).map((item) => ({ ...item, key: nextKey() })),
  }
}

const filled = (items: DraftItem[]) => items.filter((item) => item.text.trim())

/** Bỏ ý trống rồi dựng nội dung gửi server. */
export function toContent(draft: Draft): MinutesContent {
  const point = ({ text, evidence }: DraftItem): MinutesPoint => ({ text: text.trim(), evidence: evidence ?? [] })
  return {
    overview: draft.overview.trim(),
    topics: draft.topics
      .filter((topic) => topic.title.trim() || filled(topic.points).length)
      .map((topic) => ({ title: topic.title.trim(), points: filled(topic.points).map(point), evidence: topic.evidence ?? [] })),
    decisions: filled(draft.decisions).map(point),
    openIssues: filled(draft.openIssues).map((item) => ({ text: item.text.trim(), mentionedUserIds: item.mentionedUserIds ?? [] })),
  }
}

/** Chủ đề có ý nhưng thiếu tên thì server từ chối, báo trước tại chỗ. */
export const untitledTopic = (draft: Draft) => draft.topics.find((topic) => !topic.title.trim() && filled(topic.points).length > 0)

export function move<T>(items: T[], index: number, step: 1 | -1): T[] {
  const target = index + step
  if (target < 0 || target >= items.length) return items
  const next = [...items]
  ;[next[index], next[target]] = [next[target]!, next[index]!]
  return next
}

const drafts = new Map<string, SavedDraft>()
session.subscribe(() => { if (session.get().status === 'anonymous') drafts.clear() })
export const minutesDrafts = {
  get: (meetingId: string) => drafts.get(meetingId),
  set: (meetingId: string, saved: SavedDraft) => void drafts.set(meetingId, saved),
  clear: (meetingId: string) => void drafts.delete(meetingId),
}
