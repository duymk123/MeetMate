export function transcriptPage(meetingId: string, from: number, accessToken: string, signal: AbortSignal) {
  const url = new URL('/api/v1/transcripts/' + encodeURIComponent(meetingId) + '/segments', import.meta.env.VITE_API_BASE_URL)
  url.searchParams.set('fromMs', String(from))
  return fetch(url, { headers: { Authorization: 'Bearer ' + accessToken }, signal })
}
