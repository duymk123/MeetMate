import { AiSettingsPanel } from '@/components/features/admin/ai-settings-panel'
import { AppCatalogEditor } from '@/components/features/admin/app-catalog-editor'
import { FocusThresholdsForm } from '@/components/features/admin/focus-thresholds-form'
import { RetentionSettings } from '@/components/features/admin/retention-settings'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'

/**
 * SCR-19 Quản trị, chỉ ADMIN. Tab "Giám sát" là UC-ADM-03, tab "Lưu trữ" là UC-ADM-04. Tab Người dùng, Thống kê
 * do người phụ trách use case thêm vào đây.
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
      </Tabs>
    </section>
  )
}
