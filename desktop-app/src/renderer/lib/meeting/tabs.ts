import type { MeetingStatus } from '@/lib/api/meetings'

/** Các tab của SCR-08 và phần cuộc họp ở SCR-06 (UC-MEET-03 bước 1, A1, A2, A6). `status` rỗng là mọi trạng thái. */
export const MEETING_TABS = {
  all: { label: 'Tất cả', status: [], sort: 'scheduledStartAt,desc', empty: 'Chưa có cuộc họp nào' },
  upcoming: { label: 'Sắp tới', status: ['SCHEDULED'], sort: 'scheduledStartAt,asc', empty: 'Chưa có cuộc họp nào sắp tới' },
  live: { label: 'Đang diễn ra', status: ['LIVE', 'PAUSED'], sort: 'scheduledStartAt,asc', empty: 'Không có cuộc họp nào đang diễn ra' },
  ended: { label: 'Đã kết thúc', status: ['ENDED'], sort: 'scheduledStartAt,desc', empty: 'Chưa có cuộc họp nào đã kết thúc' },
} satisfies Record<string, { label: string; status: MeetingStatus[]; sort: string; empty: string }>
export type MeetingTab = keyof typeof MEETING_TABS
