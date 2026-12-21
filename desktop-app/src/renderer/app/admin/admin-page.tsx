import { AppCatalogEditor } from '@/components/features/admin/app-catalog-editor'
import { FocusThresholdsForm } from '@/components/features/admin/focus-thresholds-form'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'

/**
 * SCR-19 Quản trị, chỉ ADMIN. Tab "Giám sát" là UC-ADM-03. Tab Người dùng, AI, Lưu trữ, Thống kê do người phụ trách
 * use case thêm vào đây.
 */
export function AdminPage() {
  return (
    <section className="max-w-4xl space-y-4">
      <h1 className="text-2xl font-semibold">Quản trị</h1>
      <Tabs defaultValue="focus">
        <TabsList>
          <TabsTrigger value="focus">Giám sát</TabsTrigger>
        </TabsList>
        <TabsContent value="focus" className="space-y-10">
          <FocusThresholdsForm />
          <AppCatalogEditor />
        </TabsContent>
      </Tabs>
    </section>
  )
}
