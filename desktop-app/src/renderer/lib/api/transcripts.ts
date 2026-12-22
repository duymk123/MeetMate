import { api } from './client'

export type RestLine = {
  segmentId: string
  startMs: number
  endMs: number
  speaker: { speakerKey: string; displayName: string }
  text: string
  confidence: number
  lowConfidence?: boolean
  audioAvailable?: boolean
}

export type ReviewSegment = RestLine & { version: number; edited: boolean }
export type Participant = { userId: string; displayName: string; status: string }

type Page = {
  segments: ReviewSegment[]
  hasMore: boolean
  nextFromMs?: number | null
  audioExpiresAt?: string | null
  transcriptExpiresAt?: string | null
}

type Meeting = {
  teamId?: string
  myRole: 'HOST' | 'PARTICIPANT'
  myStatus?: string
  invitees?: Participant[]
  title: string
  status: string
  startedAt?: string
  pauses?: { pausedAtMs: number; resumedAtMs?: number | null }[]
}
type Bookmark = { bookmarkId: string; offsetMs: number; note?: string | null }
type AudioLink = { url: string; contentType: string; expiresAt: string }
export type SpeakerLabel = {
  label: string
  displayName?: string
  assignedUserId?: string | null
  guestName?: string | null
  segmentCount: number
  samples: ReviewSegment[]
  version: number
}

type SegmentEdit = { version: number; text?: string; speakerUserId?: string; speakerGuestName?: string }
type Assignment = { version: number } & ({ userId: string } | { guestName: string })

const editErrors = {
  CONCURRENT_UPDATE: 'Phiên âm vừa được sửa ở nơi khác. Hãy tải lại trước khi sửa tiếp.',
  NOT_A_PARTICIPANT: 'Người này không còn thuộc cuộc họp.',
  INVALID_STATE: 'Chỉ có thể sửa khi cuộc họp đã kết thúc.',
  TRANSCRIPT_EXPIRED: 'Phiên âm đã hết hạn lưu.',
  FORBIDDEN: 'Chỉ chủ trì được sửa phiên âm.',
}

const transcriptPath = (id: string) => '/transcripts/' + encodeURIComponent(id)

export type SearchMatch = Pick<RestLine, 'segmentId' | 'startMs' | 'speaker' | 'text'> & {
  highlights: { start: number; end: number }[]
}
type SearchResult = { total: number; matches: SearchMatch[] }
type TeamSearch = {
  content: (SearchResult & { meetingId: string; title: string; startedAt: string })[]
  page: { size: number; number: number; totalElements: number; totalPages: number }
}

export const searchApi = {
  meeting: (id: string, q: string, signal: AbortSignal) =>
    api<SearchResult>(transcriptPath(id) + '/search', { query: { q }, signal }),
  team: (teamId: string, q: string, page: number, signal: AbortSignal) =>
    api<TeamSearch>('/transcripts/search', { query: { teamId, q, page }, signal }),
}

export type Processing = {
  status: 'NOT_STARTED' | 'PENDING' | 'TRANSCRIBING' | 'SUMMARIZING' | 'EXTRACTING' | 'COMPLETED' | 'FAILED'
  failureReason?: string | null
}

export const reviewApi = {
  updateSegment: (id: string, segment: string, body: SegmentEdit) =>
    api<ReviewSegment>(transcriptPath(id) + '/segments/' + encodeURIComponent(segment),
      { method: 'PATCH', body, errorMessages: editErrors }),
  assignSpeaker: (id: string, label: string, body: Assignment) =>
    api<SpeakerLabel>(transcriptPath(id) + '/speakers/' + encodeURIComponent(label),
      { method: 'PUT', body, errorMessages: editErrors }),
  minutesState: async (id: string, signal: AbortSignal) => {
    const { processing, status } = await api<{ processing: Processing; status?: string | null }>(
      '/meetings/' + encodeURIComponent(id) + '/minutes', { signal })
    return { processing, status }
  },
  meeting: (id: string, signal: AbortSignal) => api<Meeting>('/meetings/' + encodeURIComponent(id), { signal }),
  bookmarks: (id: string, signal: AbortSignal) =>
    api<Bookmark[]>('/meetings/' + encodeURIComponent(id) + '/bookmarks', { signal }),
  speakers: (id: string, signal: AbortSignal) => api<SpeakerLabel[]>(transcriptPath(id) + '/speakers', { signal }),
  audio: (id: string, segment: string, signal: AbortSignal) =>
    api<AudioLink>(transcriptPath(id) + '/segments/' + encodeURIComponent(segment) + '/audio', { signal }),
}

export function transcriptPage(meetingId: string, fromMs: number, signal: AbortSignal) {
  return api<Page>('/transcripts/' + encodeURIComponent(meetingId) + '/segments', {
    query: { fromMs },
    signal,
  })
}
