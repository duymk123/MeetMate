import { Bell, CalendarDays, Focus, ListChecks, NotebookText, Users, type LucideIcon } from 'lucide-react'

/** Tên các loại thông báo ở SCR-18, gom theo chủ đề. Loại lạ từ server vẫn hiện bằng mã của nó. */
export const NOTIFICATION_GROUPS: { title: string; icon: LucideIcon; types: Record<string, string> }[] = [
  { title: 'Cuộc họp', icon: CalendarDays, types: {
    MEETING_SCHEDULED: 'Được mời họp', MEETING_UPDATED: 'Cuộc họp thay đổi', MEETING_CANCELLED: 'Cuộc họp bị hủy',
    MEETING_REMINDER: 'Nhắc sắp tới giờ họp', MEETING_STARTED: 'Cuộc họp đã bắt đầu',
  } },
  { title: 'Biên bản', icon: NotebookText, types: {
    MINUTES_DRAFT_READY: 'Biên bản nháp sẵn sàng', MINUTES_PUBLISHED: 'Biên bản được phát hành', PROCESSING_FAILED: 'AI xử lý lỗi',
  } },
  { title: 'Công việc', icon: ListChecks, types: {
    TASKS_SUGGESTED: 'Có việc chờ duyệt', TASK_ASSIGNED: 'Được giao việc', TASK_DONE: 'Việc đã hoàn thành',
    TASK_DUE_SOON: 'Việc sắp tới hạn', TASK_OVERDUE: 'Việc quá hạn',
  } },
  { title: 'Nhóm', icon: Users, types: {
    TEAM_INVITED: 'Lời mời vào nhóm', TEAM_MEMBER_JOINED: 'Có thành viên mới', TEAM_MEMBER_REMOVED: 'Bị đưa ra khỏi nhóm',
  } },
  { title: 'Giám sát tập trung', icon: Focus, types: {
    FOCUS_REPORT_READY: 'Báo cáo tập trung sẵn sàng', FOCUS_DISPUTE_SUBMITTED: 'Có giải trình mới', FOCUS_DISPUTE_RESOLVED: 'Giải trình được xử lý',
  } },
]

export const notificationIcon = (type: string): LucideIcon => NOTIFICATION_GROUPS.find((group) => type in group.types)?.icon ?? Bell
