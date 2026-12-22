import { api } from './client'
import type { ErrorMessages } from './errors'
import type { PersonRef } from './meetings'
import type { Processing } from './transcripts'

// Biên bản của meeting-service (UC-SUM-02 đến UC-SUM-06).

export type MinutesPoint = { text: string; evidence?: string[] }
export type MinutesTopic = { title: string; points: MinutesPoint[]; evidence?: string[] }
export type MinutesContent = {
  overview: string
  topics: MinutesTopic[]
  decisions: MinutesPoint[]
  openIssues: { text: string; mentionedUserIds?: string[] }[]
  /** Server tự điền. */
  actionItemIds?: string[]
}
export type MinutesVersionSummary = {
  versionNumber: number
  source: 'AI' | 'HOST'
  createdBy?: PersonRef | null
  createdAt: string
  published?: boolean
}
export type MinutesVersion = MinutesVersionSummary & { content: MinutesContent; aiGenerated: boolean }
export type MinutesView = {
  meetingId: string
  status?: 'DRAFT' | 'PUBLISHED' | null
  minutes?: MinutesVersion | null
  latestVersionNumber?: number | null
  publishedVersionNumber?: number | null
  publishedAt?: string | null
  publishedBy?: PersonRef | null
  canEdit?: boolean
  regenerateRemaining?: number
  transcriptAvailable?: boolean
  processing: Processing
}
export type ExportFormat = 'md' | 'docx' | 'pdf'

const errorMessages: ErrorMessages = {
  NOT_FOUND: 'Không tìm thấy biên bản, hoặc bạn không có quyền xem.',
  FORBIDDEN: 'Chỉ chủ trì được thực hiện thao tác này.',
  MINUTES_EXPIRED: 'Biên bản đã bị xóa vì hết thời gian lưu.',
  MINUTES_EMPTY: 'Biên bản đang trống. Hãy viết nội dung trước khi phát hành.',
  INVALID_STATE: 'Trạng thái biên bản vừa thay đổi. Hãy xem lại.',
  CONCURRENT_UPDATE: 'Đã có phiên bản biên bản mới hơn.',
  REPROCESS_LIMIT_REACHED: 'Đã dùng hết số lần tạo lại bằng AI cho cuộc họp này.',
  PROCESSING_IN_PROGRESS: 'AI đang xử lý cuộc họp này. Hãy chờ xong rồi tạo lại.',
  TRANSCRIPT_EXPIRED: 'Phiên âm đã hết thời gian lưu nên không tạo lại được.',
  AI_SERVICE_UNAVAILABLE: 'Dịch vụ AI chưa sẵn sàng. Lần này không tính vào số lần tạo lại.',
  EXPORT_FAILED: 'Chưa dựng được file. Vui lòng thử lại.',
}

export const minutesKeys = {
  view: (id: string) => ['minutes', id, 'view'] as const,
  all: (id: string) => ['minutes', id] as const,
  versions: (id: string) => ['minutes', id, 'versions'] as const,
  version: (id: string, n: number) => ['minutes', id, 'versions', n] as const,
}

const path = (id: string, action = '') => '/meetings/' + encodeURIComponent(id) + '/minutes' + action

/** Tên file trong Content-Disposition, ưu tiên `filename*` UTF-8 (RFC 5987). */
export function fileNameFrom(header: string | null): string | null {
  const encoded = header?.match(/filename\*=UTF-8''([^;]+)/i)?.[1]
  if (encoded) {
    try { return decodeURIComponent(encoded) } catch { /* Tên hỏng thì dùng filename thường. */ }
  }
  return header?.match(/filename="?([^";]+)"?/i)?.[1] ?? null
}

export const minutesApi = {
  view: (id: string, signal?: AbortSignal) => api<MinutesView>(path(id), { signal, errorMessages }),
  save: (id: string, baseVersionNumber: number | null, content: MinutesContent) =>
    api<MinutesView>(path(id), { method: 'PUT', body: { baseVersionNumber, content }, errorMessages }),
  versions: (id: string, signal?: AbortSignal) =>
    api<MinutesVersionSummary[]>(path(id, '/versions'), { signal, errorMessages }),
  version: (id: string, n: number, signal?: AbortSignal) =>
    api<MinutesVersion>(path(id, '/versions/' + n), { signal, errorMessages }),
  publish: (id: string, versionNumber: number) =>
    api<MinutesView>(path(id, '/publish'), { method: 'POST', body: { versionNumber }, errorMessages }),
  reopen: (id: string) => api<MinutesView>(path(id, '/reopen'), { method: 'POST', errorMessages }),
  regenerate: (id: string, reextractTasks: boolean) =>
    api<Processing>(path(id, '/regenerate'), { method: 'POST', body: { reextractTasks }, errorMessages }),
  async export(id: string, format: ExportFormat, versionNumber?: number): Promise<{ blob: Blob; name: string }> {
    let name: string | null = null
    const blob = await api<Blob>(path(id, '/export'), {
      query: { format, versionNumber }, responseType: 'blob', errorMessages,
      onResponse: ({ headers }) => { name = fileNameFrom(headers.get('Content-Disposition')) },
    })
    return { blob, name: name ?? 'bien-ban.' + format }
  },
}
