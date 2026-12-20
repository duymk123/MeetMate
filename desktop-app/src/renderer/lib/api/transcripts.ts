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

type Page = {
  segments: RestLine[]
  hasMore: boolean
  nextFromMs?: number | null
  audioExpiresAt?: string | null
  transcriptExpiresAt?: string | null
}

type Meeting = {
  title: string
  status: string
  startedAt?: string
  pauses?: { pausedAtMs: number; resumedAtMs?: number | null }[]
}
type Bookmark = { bookmarkId: string; offsetMs: number; note?: string | null }
type AudioLink = { url: string; contentType: string; expiresAt: string }
type SpeakerLabel = { label: string; displayName?: string; segmentCount: number; samples: RestLine[]; version: number }

const transcriptPath = (id: string) => '/transcripts/' + encodeURIComponent(id)

export const reviewApi = {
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
