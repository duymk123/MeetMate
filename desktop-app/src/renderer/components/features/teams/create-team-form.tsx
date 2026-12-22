import { useRef } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select } from '@/components/ui/select'
import { teamsApi, type TeamDetail } from '@/lib/api/teams'

const schema = z.object({
  name: z.string().trim().min(3, 'Nhập ít nhất 3 ký tự.').max(100),
  description: z.string().trim().max(500),
  timezone: z.string().min(1, 'Chọn múi giờ.'),
})
const timezones = Array.from(new Set(['Asia/Ho_Chi_Minh', 'UTC', ...Intl.supportedValuesOf('timeZone')])).sort()

export function CreateTeamForm({ onCreated, onCancel }: { onCreated: (team: TeamDetail) => void; onCancel: () => void }) {
  const attempt = useRef<{ payload: string; key: string } | null>(null)
  const pending = useRef(false)
  const { register, handleSubmit, setError, formState: { errors, isSubmitting } } = useForm({
    resolver: zodResolver(schema),
    defaultValues: { name: '', description: '', timezone: 'Asia/Ho_Chi_Minh' },
  })

  async function submit(values: z.infer<typeof schema>) {
    if (pending.current) return
    pending.current = true
    const body = { ...values, description: values.description || undefined }
    const payload = JSON.stringify(body)
    try {
      if (attempt.current?.payload !== payload) attempt.current = { payload, key: crypto.randomUUID() }
      onCreated(await teamsApi.create(body, attempt.current.key))
    } catch (error) {
      setError('root', { message: error instanceof Error ? error.message : 'Tạo nhóm thất bại.' })
    } finally {
      pending.current = false
    }
  }

  return (
    <form onSubmit={event => handleSubmit(submit)(event)} className="space-y-4 rounded-lg border bg-card p-5">
      <div className="space-y-2">
        <Label htmlFor="team-name">Tên nhóm</Label>
        <Input id="team-name" maxLength={100} {...register('name')} aria-invalid={!!errors.name} />
        {errors.name && <p role="alert" className="text-sm text-destructive">{errors.name.message}</p>}
      </div>
      <div className="space-y-2">
        <Label htmlFor="team-description">Mô tả (tùy chọn)</Label>
        <Input id="team-description" maxLength={500} {...register('description')} />
      </div>
      <div className="space-y-2">
        <Label htmlFor="team-timezone">Múi giờ</Label>
        <Select id="team-timezone" {...register('timezone')}>
          {timezones.map(zone => <option key={zone}>{zone}</option>)}
        </Select>
      </div>
      {errors.root && <p role="alert" className="text-sm text-destructive">{errors.root.message}</p>}
      <div className="flex gap-2">
        <Button type="submit" disabled={isSubmitting}>{isSubmitting ? 'Đang tạo…' : 'Tạo'}</Button>
        <Button type="button" variant="outline" disabled={isSubmitting} onClick={onCancel}>Hủy</Button>
      </div>
    </form>
  )
}
