import { AiSettingsPanel } from '@/components/features/admin/ai-settings-panel'
import { AppCatalogEditor } from '@/components/features/admin/app-catalog-editor'
import { FocusThresholdsForm } from '@/components/features/admin/focus-thresholds-form'
import { RetentionSettings } from '@/components/features/admin/retention-settings'
import { UsageStats } from '@/components/features/admin/usage-stats'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'

/**
 * SCR-19 Quản trị, chỉ ADMIN. Mỗi tab tải dữ liệu riêng khi mở.
 */
export function AdminPage() {
  return (
    <section className="max-w-4xl space-y-4">
      <h1 className="text-2xl font-semibold">Quản trị</h1>
      <Tabs defaultValue="focus">
        <TabsList>
          <TabsTrigger value="focus">Giám sát</TabsTrigger>
          <TabsTrigger value="ai">AI</TabsTrigger>
          <TabsTrigger value="retention">Lưu trữ</TabsTrigger>
          <TabsTrigger value="stats">Thống kê</TabsTrigger>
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
      </Tabs>
    </section>
  )
}
