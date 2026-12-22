import type { Priority, TaskAction, TaskStatus } from '@/lib/api/tasks'

export const TASK_STATUS_LABELS: Record<TaskStatus, string> = {
  SUGGESTED: 'Chờ duyệt',
  OPEN: 'Cần làm',
  IN_PROGRESS: 'Đang làm',
  DONE: 'Đã xong',
  REJECTED: 'Đã loại',
  CANCELLED: 'Đã hủy',
}
export const PRIORITY_LABELS: Record<Priority, string> = { LOW: 'Ưu tiên thấp', MEDIUM: 'Ưu tiên vừa', HIGH: 'Ưu tiên cao' }

/** Cột Kanban và bước chuyển hợp lệ giữa các cột (mục 9.4 SYSTEM-OVERVIEW, UC-TASK-05 E2). */
export const BOARD_COLUMNS = ['OPEN', 'IN_PROGRESS', 'DONE'] as const
export type BoardColumn = (typeof BOARD_COLUMNS)[number]

export function actionBetween(from: TaskStatus, to: TaskStatus): TaskAction | null {
  if (from === 'OPEN' && to === 'IN_PROGRESS') return 'start'
  if (from === 'IN_PROGRESS' && to === 'DONE') return 'complete'
  if (from === 'DONE' && to === 'IN_PROGRESS') return 'reopen'
  return null
}
