import { useId, useState, type FormEvent } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { RadioGroup, RadioGroupItem } from '@/components/ui/radio-group'
import { Skeleton } from '@/components/ui/skeleton'
import { Textarea } from '@/components/ui/textarea'
import { useAction } from '@/hooks/use-api'
import { adminFocusApi, adminFocusKeys } from '@/lib/api/admin-focus'
import { ApiError } from '@/lib/api/errors'
import type { AppCategory, CatalogItem } from '@/lib/api/focus'
import {
  CATEGORIES, catalogFieldOf, checkCatalogItem, toCatalogDraft, type CatalogDraft, type CatalogField,
} from '@/lib/focus/admin-rules'
import { APP_CATEGORY_LABELS } from '@/lib/focus/labels'
import { confirmer } from '@/lib/confirmer'

const CATEGORY_HINTS: Record<AppCategory, string> = {
  MEETING: 'Luôn hợp lệ, không bao giờ tạo cảnh báo.',
  WORK: 'Không tạo cảnh báo.',
  SOCIAL: 'Tạo cảnh báo, trừ khi nhóm đặt làm ngoại lệ.',
  VIDEO: 'Tạo cảnh báo, trừ khi nhóm đặt làm ngoại lệ.',
  GAME: 'Tạo cảnh báo, trừ khi nhóm đặt làm ngoại lệ.',
  OTHER: 'Tạo cảnh báo, trừ khi nhóm đặt làm ngoại lệ.',
}

const EMPTY: CatalogDraft = { itemKey: '', displayName: '', category: '', processNames: '', windowTitleKeywords: '' }

type Editing = { mode: 'create' } | { mode: 'edit'; itemKey: string }

/** SCR-07 đọc danh mục qua khóa này; đổi danh mục xong thì tải lại cả hai. */
function invalidateCatalog(client: ReturnType<typeof useQueryClient>) {
  void client.invalidateQueries({ queryKey: adminFocusKeys.catalog })
  void client.invalidateQueries({ queryKey: ['focus', 'app-catalog'] })
}

/** UC-ADM-03: danh mục ứng dụng theo nhóm. Mỗi lần thêm, sửa, xóa thì phiên bản danh mục tăng. */
export function AppCatalogEditor() {
  const id = useId()
  const client = useQueryClient()
  const catalog = useQuery({ queryKey: adminFocusKeys.catalog, queryFn: adminFocusApi.catalog })
  const [editing, setEditing] = useState<Editing | null>(null)
  const { busy, run } = useAction()

  async function remove(item: CatalogItem) {
    if (!await confirmer.ask(
      'Máy người dùng sẽ không còn nhận diện ứng dụng này, '
      + 'và nhóm đang đặt nó làm ngoại lệ sẽ mất ngoại lệ đó.',
      { title: `Xóa ${item.displayName} khỏi danh mục?`, confirmLabel: 'Xóa', destructive: true })) return
    await run(async () => {
      try {
        await adminFocusApi.deleteItem(item.itemKey)
      } catch (error) {
        if (error instanceof ApiError && error.code === 'NOT_FOUND') invalidateCatalog(client)
        throw error
      }
    }, () => {
      invalidateCatalog(client)
      toast.success(`Đã xóa ${item.displayName}.`)
    })
  }

  return (
    <section aria-labelledby={id + '-title'} className="space-y-4">
      <h2 id={id + '-title'} className="text-lg font-semibold">Danh mục ứng dụng</h2>
      {catalog.isPending && <Skeleton className="h-64" aria-label="Đang tải danh mục ứng dụng" />}
      {catalog.isError && (
        <div role="alert">
          Không tải được danh mục ứng dụng. {catalog.error.message}{' '}
          <Button onClick={() => catalog.refetch()}>Thử lại</Button>
        </div>
      )}
      {catalog.isSuccess && <>
        <p className="text-sm text-muted-foreground">
          Phiên bản {catalog.data.catalogVersion}. Máy người dùng nhận danh mục mới khi mở phiên giám sát kế tiếp. Mục
          nhận diện bằng tên tiến trình trước, rồi mới tới từ khóa trong tiêu đề cửa sổ. Trang web chỉ nhận được bằng
          từ khóa.
        </p>
        {editing?.mode === 'create'
          ? <CatalogItemForm items={catalog.data.items} onClose={() => setEditing(null)} />
          : <Button disabled={editing !== null || busy} onClick={() => setEditing({ mode: 'create' })}>Thêm ứng dụng</Button>}
        {catalog.data.items.length === 0 && <p>Danh mục chưa có ứng dụng nào.</p>}
        {CATEGORIES.map(category => {
          const items = catalog.data.items.filter(item => item.category === category)
            .sort((a, b) => a.displayName.localeCompare(b.displayName, 'vi'))
          return (
            <section key={category} aria-labelledby={id + category} className="space-y-2">
              <h3 id={id + category} className="font-medium">{APP_CATEGORY_LABELS[category]}</h3>
              <p className="text-sm text-muted-foreground">{CATEGORY_HINTS[category]}</p>
              {items.length === 0 && <p className="text-sm">Chưa có ứng dụng nào.</p>}
              <ul className="space-y-2">
                {items.map(item => (
                  <li key={item.itemKey}>
                    {editing?.mode === 'edit' && editing.itemKey === item.itemKey
                      ? <CatalogItemForm item={item} items={catalog.data.items} onClose={() => setEditing(null)} />
                      : <CatalogRow item={item} locked={editing !== null || busy}
                        onEdit={() => setEditing({ mode: 'edit', itemKey: item.itemKey })}
                        onDelete={() => void remove(item)} />}
                  </li>
                ))}
              </ul>
            </section>
          )
        })}
      </>}
    </section>
  )
}

function CatalogRow({ item, locked, onEdit, onDelete }: {
  item: CatalogItem; locked: boolean; onEdit: () => void; onDelete: () => void
}) {
  return (
    <div className="flex items-start justify-between gap-4 rounded-md border p-3">
      <div className="space-y-1 text-sm">
        <p className="font-medium">
          {item.displayName} {item.system && <Badge variant="secondary">Hệ thống</Badge>}
        </p>
        <p className="text-muted-foreground">Khóa: {item.itemKey}</p>
        {item.processNames.length > 0 && <p>Tiến trình: {item.processNames.join(', ')}</p>}
        {item.windowTitleKeywords.length > 0 && (
          <p>Từ khóa tiêu đề: {item.windowTitleKeywords.map(keyword => `“${keyword}”`).join(', ')}</p>
        )}
      </div>
      <div className="flex shrink-0 gap-2">
        <Button size="sm" variant="outline" disabled={locked} aria-label={`Sửa ${item.displayName}`} onClick={onEdit}>
          Sửa
        </Button>
        {!item.system && (
          <Button size="sm" variant="outline" disabled={locked} aria-label={`Xóa ${item.displayName}`} onClick={onDelete}>
            Xóa
          </Button>
        )}
      </div>
    </div>
  )
}

/** Thêm mục khi không có `item`. Mục hệ thống luôn ở nhóm ứng dụng họp. */
function CatalogItemForm({ item, items, onClose }: { item?: CatalogItem; items: CatalogItem[]; onClose: () => void }) {
  const id = useId()
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [draft, setDraft] = useState<CatalogDraft>(() => (item ? toCatalogDraft(item) : EMPTY))
  const [submitted, setSubmitted] = useState(false)
  const [serverErrors, setServerErrors] = useState<Partial<Record<CatalogField, string>>>({})
  const checked = checkCatalogItem(draft, items, item?.itemKey ?? null)
  const errors = submitted ? { ...serverErrors, ...checked.errors } : serverErrors
  const categories = item?.system ? (['MEETING'] as const) : CATEGORIES

  function change(field: CatalogField, value: string) {
    setDraft(current => ({ ...current, [field]: value }))
    setServerErrors(current => ({ ...current, [field]: undefined }))
  }

  async function save(event: FormEvent) {
    event.preventDefault()
    setSubmitted(true)
    const body = checked.body
    if (!body) return
    await run(async () => {
      try {
        return item
          ? await adminFocusApi.updateItem(item.itemKey, { ...body, version: item.version })
          : await adminFocusApi.createItem(body)
      } catch (error) {
        if (error instanceof ApiError) {
          if (error.code === 'CONCURRENT_UPDATE' || error.code === 'NOT_FOUND') {
            invalidateCatalog(client)
            onClose()
          }
          if (error.code === 'CATALOG_ITEM_EXISTS') {
            invalidateCatalog(client)
            setServerErrors({ itemKey: 'Đã có mục dùng khóa này.' })
          }
          const fields = (error.fieldErrors ?? []).flatMap(field => {
            const name = catalogFieldOf(field.field)
            return name ? [[name, field.code === 'DUPLICATE' ? 'Trùng với một mục khác trong danh mục.' : 'Giá trị không hợp lệ.']] : []
          })
          if (fields.length > 0) setServerErrors(Object.fromEntries(fields))
        }
        throw error
      }
    }, saved => {
      invalidateCatalog(client)
      toast.success(item ? `Đã lưu ${saved.displayName}.` : `Đã thêm ${saved.displayName}.`)
      onClose()
    })
  }

  const field = (name: CatalogField) => ({
    id: id + name,
    disabled: busy,
    'aria-invalid': errors[name] ? true : undefined,
    'aria-describedby': errors[name] ? id + name + '-error' : id + name + '-hint',
  })
  const error = (name: CatalogField) =>
    errors[name] && <p id={id + name + '-error'} className="text-sm text-destructive">{errors[name]}</p>

  return (
    <form noValidate onSubmit={event => void save(event)} aria-label={item ? `Sửa ${item.displayName}` : 'Thêm ứng dụng'}
      // relative: Radix đặt input ẩn của nhóm radio ở vị trí tuyệt đối; thiếu nó thì input thoát khỏi vùng cuộn và kéo dài cả cửa sổ.
      className="relative space-y-3 rounded-md border p-3">
      {!item && (
        <div className="space-y-1">
          <Label htmlFor={id + 'itemKey'}>Khóa</Label>
          <Input {...field('itemKey')} value={draft.itemKey} onChange={event => change('itemKey', event.target.value)} />
          <p id={id + 'itemKey-hint'} className="text-sm text-muted-foreground">
            Chữ thường không dấu, số và dấu gạch ngang, ví dụ youtube. Không đổi được sau khi thêm.
          </p>
          {error('itemKey')}
        </div>
      )}
      <div className="space-y-1">
        <Label htmlFor={id + 'displayName'}>Tên hiển thị</Label>
        <Input {...field('displayName')} value={draft.displayName}
          onChange={event => change('displayName', event.target.value)} />
        <p id={id + 'displayName-hint'} className="text-sm text-muted-foreground">Tối đa 100 ký tự.</p>
        {error('displayName')}
      </div>
      <fieldset className="space-y-1">
        <legend id={id + 'category'} className="text-sm font-medium">Nhóm</legend>
        <RadioGroup aria-labelledby={id + 'category'} value={draft.category} disabled={busy || item?.system}
          onValueChange={value => change('category', value)} className="flex flex-wrap gap-4">
          {categories.map(category => (
            <div key={category} className="flex items-center gap-2">
              <RadioGroupItem id={id + 'category-' + category} value={category} />
              <Label htmlFor={id + 'category-' + category}>{APP_CATEGORY_LABELS[category]}</Label>
            </div>
          ))}
        </RadioGroup>
        {item?.system && (
          <p className="text-sm text-muted-foreground">Ứng dụng họp có sẵn luôn thuộc nhóm này và không xóa được.</p>
        )}
        {error('category')}
      </fieldset>
      <div className="space-y-1">
        <Label htmlFor={id + 'processNames'}>Tên tiến trình</Label>
        <Textarea {...field('processNames')} value={draft.processNames}
          onChange={event => change('processNames', event.target.value)} />
        <p id={id + 'processNames-hint'} className="text-sm text-muted-foreground">
          Mỗi dòng một tên, ví dụ Zoom.exe. Không phân biệt chữ hoa, chữ thường. Tối đa 20 tên.
        </p>
        {error('processNames')}
      </div>
      <div className="space-y-1">
        <Label htmlFor={id + 'windowTitleKeywords'}>Từ khóa tiêu đề cửa sổ</Label>
        <Textarea {...field('windowTitleKeywords')} value={draft.windowTitleKeywords}
          onChange={event => change('windowTitleKeywords', event.target.value)} />
        <p id={id + 'windowTitleKeywords-hint'} className="text-sm text-muted-foreground">
          Mỗi dòng một từ khóa, dùng cho trang web, ví dụ YouTube. Nên dùng tên riêng của trang, tránh từ chung như
          video hay game. Tối đa 20 từ khóa.
        </p>
        {error('windowTitleKeywords')}
      </div>
      <div className="flex gap-2">
        <Button type="submit" size="sm" disabled={busy}>{busy ? 'Đang lưu…' : item ? 'Lưu' : 'Thêm'}</Button>
        <Button type="button" size="sm" variant="outline" disabled={busy} onClick={onClose}>Hủy</Button>
      </div>
    </form>
  )
}
