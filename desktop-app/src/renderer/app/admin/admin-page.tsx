import { AiSettingsPanel } from '@/components/features/admin/ai-settings-panel'
import { AppCatalogEditor } from '@/components/features/admin/app-catalog-editor'
import { FocusThresholdsForm } from '@/components/features/admin/focus-thresholds-form'
import { RetentionSettings } from '@/components/features/admin/retention-settings'
import { UsageStats } from '@/components/features/admin/usage-stats'
import { UsersPanel } from '@/components/features/admin/users-panel'
import { PageHeader } from '@/components/features/shell/page-header'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'

/**
 * SCR-19 Quản trị, chỉ ADMIN. Mỗi tab tải dữ liệu riêng khi mở.
 */
export function AdminPage() {
  return (
    <section className="space-y-6">
      <PageHeader title="Quản trị" description="Tài khoản, ngưỡng giám sát, dịch vụ AI và thời gian lưu của cả hệ thống." />
      <Tabs defaultValue="focus" className="gap-6">
        <TabsList>
          <TabsTrigger value="focus">Giám sát</TabsTrigger>
          <TabsTrigger value="ai">AI</TabsTrigger>
          <TabsTrigger value="retention">Lưu trữ</TabsTrigger>
          <TabsTrigger value="stats">Thống kê</TabsTrigger>
          <TabsTrigger value="users">Người dùng</TabsTrigger>
        </TabsList>
        <TabsContent value="focus" className="space-y-10">
          <FocusThresholdsForm />
          <AppCatalogEditor />
        </TabsContent>
        <TabsContent value="ai">
          <AiSettingsPanel />
        </TabsContent>
        <TabsContent value="retention">
          <RetentionSettings />
        </TabsContent>
        <TabsContent value="stats">
          <UsageStats />
        </TabsContent>
        <TabsContent value="users">
          <UsersPanel />
        </TabsContent>
      </Tabs>
    </section>
  )
}
