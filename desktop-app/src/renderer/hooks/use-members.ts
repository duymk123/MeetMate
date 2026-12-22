import { useQuery } from '@tanstack/react-query'
import { teamMembers } from '@/lib/api/team-members'

/** Thành viên hiện tại của nhóm, cho ô chọn người phụ trách và bộ lọc. */
export function useMembers(teamId: string | undefined) {
  return useQuery({
    queryKey: ['teams', teamId ?? '', 'members'],
    queryFn: teamMembers(teamId ?? '').list,
    enabled: !!teamId,
  })
}
