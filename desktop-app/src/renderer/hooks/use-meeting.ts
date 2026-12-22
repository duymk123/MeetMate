import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { meetingKeys, meetingsApi } from '@/lib/api/meetings'
import { minutesKeys } from '@/lib/api/minutes'
import { realtime } from '@/lib/realtime/connection'
import { meetingStateTopic, parseMeetingState } from '@/lib/realtime/meeting-state'

/** Chi tiết cuộc họp, tự cập nhật theo `/topic/meetings/{id}/state` khi `watch` bật. */
export function useMeeting(meetingId: string, watch = true) {
  const client = useQueryClient()
  useEffect(() => {
    if (!watch) return
    const refresh = (): void => {
      void client.invalidateQueries({ queryKey: meetingKeys.detail(meetingId) })
      void client.invalidateQueries({ queryKey: meetingKeys.terms(meetingId) })
    }
    return realtime.subscribe(meetingStateTopic(meetingId), (payload) => {
      const message = parseMeetingState(payload, meetingId)
      if (!message) return
      if (message.kind === 'PROCESSING_CHANGED' || message.kind === 'MINUTES_CHANGED') {
        void client.invalidateQueries({ queryKey: minutesKeys.all(meetingId) })
      }
      refresh()
    }, { onResync: refresh })
  }, [client, meetingId, watch])
  return useQuery({
    queryKey: meetingKeys.detail(meetingId),
    queryFn: ({ signal }) => meetingsApi.detail(meetingId, { signal }),
  })
}

/** Làm mới danh sách khi một cuộc họp đang hiện đổi trạng thái (UC-MEET-03 A5). */
export function useMeetingListUpdates(meetingIds: string[]): void {
  const client = useQueryClient()
  const key = [...new Set(meetingIds)].sort().join(',')
  useEffect(() => {
    if (!key) return
    const offs = key.split(',').map((id) => realtime.subscribe(meetingStateTopic(id), (payload) => {
      const message = parseMeetingState(payload, id)
      if (message && !message.kind.startsWith('PARTICIPANT_')) void client.invalidateQueries({ queryKey: meetingKeys.all })
    }))
    return () => offs.forEach((off) => off())
  }, [client, key])
}
