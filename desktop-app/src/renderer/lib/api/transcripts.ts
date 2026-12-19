import { api } from './client'

export type RestLine = {
  segmentId: string
  startMs: number
  endMs: number
  speaker: { speakerKey: string; displayName: string }
  text: string
  confidence: number
}

type Page = { segments: RestLine[]; hasMore: boolean; nextFromMs?: number | null }

export function transcriptPage(meetingId: string, fromMs: number, signal: AbortSignal) {
  return api<Page>('/transcripts/' + encodeURIComponent(meetingId) + '/segments', {
    query: { fromMs },
    signal,
  })
}
