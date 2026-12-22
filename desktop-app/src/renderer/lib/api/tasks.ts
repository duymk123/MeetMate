import { api } from './client'
import type { ErrorMessages } from './errors'
import type { PageMeta, PersonRef } from './meetings'

// Công việc của task-service (UC-TASK-02 đến UC-TASK-06, UC-TASK-08).

export type TaskStatus = 'SUGGESTED' | 'OPEN' | 'IN_PROGRESS' | 'DONE' | 'REJECTED' | 'CANCELLED'
export type Priority = 'LOW' | 'MEDIUM' | 'HIGH'
export type DueFilter = 'OVERDUE' | 'NEXT_7_DAYS' | 'NONE'

export type TaskSummary = {
  taskId: string
  teamId: string
  teamName?: string
  title: string
  status: TaskStatus
  priority: Priority
  assignee?: PersonRef | null
  dueAt?: string | null
  overdue: boolean
  meetingId?: string | null
  meetingTitle?: string | null
  aiExtracted?: boolean
  updatedAt?: string
  version: number
}
export type TaskSource = {
  meetingId: string
  meetingTitle?: string
  meetingDate?: string
  segmentIds: string[]
  quote: string
  speakerName?: string | null
  startMs?: number | null
  /** 0 đến 1. */
  confidence?: number | null
  /** Tên như được nhắc trong phiên âm. */
  suggestedAssigneeName?: string | null
  originalDueText?: string | null
}
export type TaskDetail = TaskSummary & {
  description?: string | null
  createdBy?: PersonRef | null
  createdAt: string
  source?: TaskSource | null
  permissions: { canEdit: boolean; canChangeStatus: boolean; canCancel: boolean; canReview: boolean }
}
export type TaskPage = { content: TaskSummary[]; page: PageMeta }
export type TaskInput = {
  title: string
  description?: string | null
  assigneeId?: string | null
  dueAt?: string | null
  priority?: Priority
}
export type TaskFilter = {
  teamId: string
  status?: TaskStatus[]
  assigneeId?: string
  unassigned?: boolean
  meetingId?: string
  due?: DueFilter
  priority?: Priority
  q?: string
  page?: number
  size?: number
  sort?: string
}
export type ReviewDecision = { taskId: string; action: 'ACCEPT' | 'REJECT'; version: number; edits?: TaskInput }
export type ReviewResult = {
  results: { taskId: string; outcome: 'ACCEPTED' | 'REJECTED' | 'FAILED'; errorCode?: string | null; task?: TaskDetail | null }[]
}
export type TaskHistoryEntry = {
  entryId: string
  kind: 'CREATED' | 'FIELD_CHANGED' | 'STATUS_CHANGED' | 'NOTE'
  field?: 'title' | 'description' | 'assigneeId' | 'dueAt' | 'priority' | 'status' | null
  oldValue?: string | null
  newValue?: string | null
  note?: string | null
  /** null khi hệ thống thay đổi, ví dụ bỏ người phụ trách vì rời nhóm. */
  changedBy?: PersonRef | null
  changedAt: string
}
export type TaskAction = 'start' | 'complete' | 'reopen' | 'cancel'

export const taskErrors = {
  NOT_FOUND: 'Không tìm thấy công việc, hoặc bạn không có quyền xem.',
  FORBIDDEN: 'Bạn không có quyền thay đổi công việc này.',
  ASSIGNEE_NOT_TEAM_MEMBER: 'Người phụ trách không còn trong nhóm. Hãy chọn người khác.',
  INVALID_STATE: 'Công việc đã đổi trạng thái nên không sửa được nữa.',
  INVALID_TRANSITION: 'Không chuyển được sang trạng thái này. Việc cần được bắt đầu trước khi hoàn thành.',
  CONCURRENT_UPDATE: 'Công việc vừa được người khác thay đổi. Hãy xem lại rồi thử tiếp.',
  TEAM_SERVICE_UNAVAILABLE: 'Chưa kiểm được thành viên nhóm. Vui lòng thử lại sau.',
  VALIDATION_ERROR: 'Vui lòng kiểm tra lại thông tin công việc.',
} satisfies ErrorMessages

export const taskKeys = {
  all: ['tasks'] as const,
  mine: (filter: object) => ['tasks', 'mine', filter] as const,
  team: (filter: TaskFilter) => ['tasks', 'team', filter] as const,
  suggestions: (scope: { meetingId?: string; teamId?: string }) => ['tasks', 'suggestions', scope] as const,
  detail: (id: string) => ['tasks', 'detail', id] as const,
  history: (id: string) => ['tasks', 'detail', id, 'history'] as const,
}

const path = (id: string, action = '') => '/tasks/' + encodeURIComponent(id) + action

export const tasksApi = {
  mine: (filter: { status?: TaskStatus[]; teamId?: string; due?: DueFilter; page?: number; size?: number }, signal?: AbortSignal) =>
    api<TaskPage>('/tasks/me', { query: filter, signal, errorMessages: taskErrors }),
  team: (filter: TaskFilter, signal?: AbortSignal) =>
    api<TaskPage>('/tasks', { query: filter, signal, errorMessages: taskErrors }),
  detail: (id: string, signal?: AbortSignal) => api<TaskDetail>(path(id), { signal, errorMessages: taskErrors }),
  history: (id: string, signal?: AbortSignal) =>
    api<TaskHistoryEntry[]>(path(id, '/history'), { signal, errorMessages: taskErrors }),
  create: (body: TaskInput & { teamId: string; meetingId?: string }, key: string) =>
    api<TaskDetail>('/tasks', { method: 'POST', body, headers: { 'Idempotency-Key': key }, errorMessages: taskErrors }),
  update: (id: string, body: TaskInput & { version: number }) =>
    api<TaskDetail>(path(id), { method: 'PATCH', body, errorMessages: taskErrors }),
  change: (id: string, action: TaskAction, version: number, reason?: string) =>
    api<TaskDetail>(path(id, '/' + action), {
      method: 'POST', body: reason ? { version, reason } : { version }, errorMessages: taskErrors,
    }),
  addNote: (id: string, note: string) =>
    api<TaskHistoryEntry>(path(id, '/notes'), { method: 'POST', body: { note }, errorMessages: taskErrors }),
  suggestions: (scope: { meetingId?: string; teamId?: string }, signal?: AbortSignal) =>
    api<{ pendingCount: number; items: TaskDetail[] }>('/tasks/suggestions', { query: scope, signal, errorMessages: {
      ...taskErrors, FORBIDDEN: 'Chỉ chủ trì cuộc họp và trưởng nhóm xem được việc gợi ý.',
    } }),
  review: (decisions: ReviewDecision[]) =>
    api<ReviewResult>('/tasks/suggestions/review', { method: 'POST', body: { decisions }, errorMessages: taskErrors }),
}
