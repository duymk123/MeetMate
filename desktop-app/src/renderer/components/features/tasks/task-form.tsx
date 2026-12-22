import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { Field } from '@/components/features/shell/field'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Select } from '@/components/ui/select'
import { Textarea } from '@/components/ui/textarea'
import type { PersonRef } from '@/lib/api/meetings'
import type { TaskInput } from '@/lib/api/tasks'
import { toLocalInput } from '@/lib/format'
import { taskSchema, type TaskValues } from '@/schemas/forms'

export type TaskDefaults = Partial<{
  title: string; description: string | null; assignee: PersonRef | null; dueAt: string | null; priority: TaskValues['priority']
}>

/** Các trường của một công việc: tạo, sửa, và sửa gợi ý trước khi chấp nhận (UC-TASK-02 đến UC-TASK-04). */
export function TaskForm({ defaults = {}, members, busy, submitLabel, onSubmit, onCancel }: {
  defaults?: TaskDefaults
  members: PersonRef[]
  busy: boolean
  submitLabel: string
  onSubmit(input: Required<TaskInput>): void
  onCancel(): void
}) {
  const { register, handleSubmit, formState: { errors } } = useForm({
    resolver: zodResolver(taskSchema),
    defaultValues: {
      title: defaults.title ?? '',
      description: defaults.description ?? '',
      // Người gợi ý đã rời nhóm thì để trống, tránh gửi lên người không hợp lệ (BR-TASK-01).
      assigneeId: members.some((member) => member.userId === defaults.assignee?.userId) ? defaults.assignee!.userId : '',
      dueAt: defaults.dueAt ? toLocalInput(defaults.dueAt) : '',
      priority: defaults.priority ?? 'MEDIUM',
    } satisfies TaskValues,
  })
  const submit = handleSubmit((values) => onSubmit({
    title: values.title,
    description: values.description || null,
    assigneeId: values.assigneeId || null,
    // Ô nhập chỉ tới phút: không đổi hạn thì giữ đúng giá trị cũ để không đặt lại cờ nhắc hạn.
    dueAt: !values.dueAt ? null
      : defaults.dueAt && toLocalInput(defaults.dueAt) === values.dueAt ? defaults.dueAt : new Date(values.dueAt).toISOString(),
    priority: values.priority,
  }))
  return (
    <form noValidate className="space-y-4" onSubmit={(event) => void submit(event)}>
      <Field id="task-title" label="Tên việc" error={errors.title?.message}>
        <Input id="task-title" maxLength={200} aria-invalid={!!errors.title} {...register('title')} />
      </Field>
      <Field id="task-description" label="Mô tả (tùy chọn)" error={errors.description?.message}>
        <Textarea id="task-description" maxLength={2000} {...register('description')} />
      </Field>
      <div className="grid gap-4 sm:grid-cols-3">
        <Field id="task-assignee" label="Người phụ trách">
          <Select id="task-assignee" {...register('assigneeId')}>
            <option value="">Chưa giao</option>
            {members.map((member) => <option key={member.userId} value={member.userId}>{member.displayName}</option>)}
          </Select>
        </Field>
        <Field id="task-due" label="Hạn"><Input id="task-due" type="datetime-local" {...register('dueAt')} /></Field>
        <Field id="task-priority" label="Ưu tiên">
          <Select id="task-priority" {...register('priority')}>
            <option value="LOW">Thấp</option><option value="MEDIUM">Vừa</option><option value="HIGH">Cao</option>
          </Select>
        </Field>
      </div>
      <div className="flex gap-2">
        <Button type="submit" disabled={busy}>{submitLabel}</Button>
        <Button type="button" variant="ghost" disabled={busy} onClick={onCancel}>Hủy</Button>
      </div>
    </form>
  )
}
