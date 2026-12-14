import { ScreenPlaceholder } from '@/components/features/shell/screen-placeholder'

/** SCR-05 giữ chỗ, là trang chính sau đăng nhập. Minh thay bằng danh sách nhóm thật. */
export function TeamsPage() {
  return <ScreenPlaceholder screen="SCR-05" title="Danh sách nhóm" useCases="UC-TEAM-01, UC-TEAM-03" owner="Minh" />
}
