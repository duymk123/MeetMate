import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { toast } from 'sonner'
import { DisputeForm } from '@/components/features/focus/dispute-form'
import { WarningItem } from '@/components/features/focus/warning-item'
import { Button } from '@/components/ui/button'
import { useAction } from '@/hooks/use-api'
import { focusApi, focusKeys, type ParticipantFocusDetail, type WarningDto } from '@/lib/api/focus'

/** Cảnh báo của tôi, kèm nút "Tôi xác nhận" và "Giải trình" (UC-FOCUS-06, UC-FOCUS-07). Dùng ở SCR-17 và SCR-11. */
export function MyWarningList({ detail }: { detail: ParticipantFocusDetail }) {
  // Chỉ để ẩn nút khi đã quá hạn. Server kiểm hạn theo đồng hồ của server.
  const [openedAt] = useState(() => Date.now())
  const canDispute = detail.disputeDeadline != null && openedAt < Date.parse(detail.disputeDeadline)
  if (detail.warnings.length === 0) return <p>Bạn không có cảnh báo nào trong cuộc họp này.</p>
  return (
    <ul className="space-y-3">
      {detail.warnings.map((warning) => (
        <li key={warning.warningId}><MyWarning warning={warning} canDispute={canDispute} /></li>
      ))}
    </ul>
  )
}

function MyWarning({ warning, canDispute }: { warning: WarningDto; canDispute: boolean }) {
  const client = useQueryClient()
  const { busy, run } = useAction()
  const [writing, setWriting] = useState(false)
  const open = warning.status === 'RAISED' || warning.status === 'ACKNOWLEDGED'

  /** Lỗi thường do trạng thái hoặc hạn đã đổi, nên thành công hay lỗi đều tải lại. */
  async function change(action: () => Promise<WarningDto>, done: string) {
    await run(action, () => toast.success(done))
    await client.invalidateQueries({ queryKey: focusKeys.mine })
  }

  if (!open) return <WarningItem warning={warning} />
  if (writing && canDispute) {
    return (
      <WarningItem warning={warning}>
        <DisputeForm busy={busy} onCancel={() => setWriting(false)}
          onSubmit={(reason) =>
            change(() => focusApi.dispute(warning.warningId, reason), 'Đã gửi giải trình cho chủ trì.')} />
      </WarningItem>
    )
  }
  return (
    <WarningItem warning={warning}>
      <div className="flex gap-2">
        {warning.status === 'RAISED' && (
          <Button size="sm" variant="outline" disabled={busy}
            onClick={() => void change(() => focusApi.acknowledge(warning.warningId), 'Đã xác nhận cảnh báo.')}>
            Tôi xác nhận
          </Button>
        )}
        {canDispute && <Button size="sm" disabled={busy} onClick={() => setWriting(true)}>Giải trình</Button>}
      </div>
    </WarningItem>
  )
}
