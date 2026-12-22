import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { FocusNudges } from '@/components/features/focus/focus-nudges'
import { NudgeSoundSwitch } from '@/components/features/profile/nudge-sound-switch'
import { activeNudges, activeWarnings, showNudges } from '@/lib/focus/nudges'
import { installFakeAuthBridge, removeFakeAuthBridge } from '@/test/fake-auth-bridge'

let notify: ReturnType<typeof installFakeAuthBridge>['notify']

beforeEach(() => {
  notify = installFakeAuthBridge().notify
})

afterEach(() => {
  removeFakeAuthBridge()
  activeNudges.set([])
  activeWarnings.set([])
  localStorage.clear()
})

it('nhắc S1: hiện trong app và thông báo Windows có chuông, không có nút "Tôi đang nghe"; hết tín hiệu thì mất', () => {
  render(<FocusNudges onListening={vi.fn()} />)
  act(() => showNudges([{ type: 'NUDGE', signal: 'S1_OFF_MEETING_APP' }]))
  const message = 'Bạn đang mở ứng dụng ngoài cuộc họp. Quay lại cuộc họp nhé'
  expect(screen.getByText(message)).toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
  // Không có deepLink: bấm thông báo chỉ mở cửa sổ, không rời phòng họp.
  expect(notify.show.mock.calls).toEqual([[{ title: 'Nhắc tập trung', body: message, silent: false }]])
  act(() => showNudges([{ type: 'NUDGE_CLEARED', signal: 'S1_OFF_MEETING_APP' }]))
  expect(screen.queryByText(message)).not.toBeInTheDocument()
})

it('nhắc S4 có nút "Tôi đang nghe"', async () => {
  const onListening = vi.fn()
  render(<FocusNudges onListening={onListening} />)
  act(() => showNudges([
    { type: 'NUDGE', signal: 'S2_ABSENT' },
    { type: 'NUDGE', signal: 'S4_IDLE_SILENT' },
  ]))
  await userEvent.click(screen.getByRole('button', { name: 'Tôi đang nghe' }))
  expect(onListening).toHaveBeenCalledOnce()
})

it('tắt tiếng chuông ở SCR-04 thì lời nhắc vẫn hiện, thông báo Windows không phát tiếng; mở lại app vẫn nhớ', async () => {
  const { unmount } = render(<NudgeSoundSwitch />)
  const toggle = screen.getByRole('switch', { name: 'Tiếng chuông khi nhắc' })
  expect(toggle).toBeChecked()
  await userEvent.click(toggle)
  expect(toggle).not.toBeChecked()
  unmount()

  render(<><NudgeSoundSwitch /><FocusNudges onListening={vi.fn()} /></>)
  expect(screen.getByRole('switch')).not.toBeChecked()
  act(() => showNudges([{ type: 'NUDGE', signal: 'S3_NOT_LOOKING' }]))
  expect(screen.getByText(/không nhìn màn hình/)).toBeInTheDocument()
  expect(notify.show).toHaveBeenLastCalledWith(expect.objectContaining({ silent: true }))

  await userEvent.click(screen.getByRole('switch'))
  act(() => showNudges([{ type: 'NUDGE', signal: 'S3_NOT_LOOKING' }]))
  expect(notify.show).toHaveBeenLastCalledWith(expect.objectContaining({ silent: false }))
})

it('cảnh báo cùng lúc với nhắc: thanh và thông báo Windows nói rõ là cảnh báo; hết tín hiệu thì mất', () => {
  render(<FocusNudges onListening={vi.fn()} />)
  act(() => showNudges([
    { type: 'NUDGE', signal: 'S2_ABSENT' },
    {
      type: 'WARNING_RAISED', signal: 'S2_ABSENT', clientEventId: 'e1', startedAt: 0,
      appCategory: null, catalogItemKey: null, confidence: 1,
    },
  ]))
  const message = 'Camera không thấy bạn. Cảnh báo được ghi vào báo cáo của bạn'
  expect(screen.getByText(message)).toBeInTheDocument()
  expect(notify.show.mock.calls).toEqual([[{ title: 'Cảnh báo tập trung', body: message, silent: false }]])
  act(() => showNudges([
    { type: 'NUDGE_CLEARED', signal: 'S2_ABSENT' },
    { type: 'WARNING_ENDED', signal: 'S2_ABSENT', clientEventId: 'e1', endedAt: 1 },
  ]))
  expect(screen.getByRole('status')).toBeEmptyDOMElement()
  expect(activeWarnings.get()).toEqual([])
})

it('cảnh báo không tạo lời nhắc mới', () => {
  render(<FocusNudges onListening={vi.fn()} />)
  act(() => showNudges([
    {
      type: 'WARNING_RAISED', signal: 'S1_OFF_MEETING_APP', clientEventId: 'e1', startedAt: 0,
      appCategory: 'VIDEO', catalogItemKey: 'youtube', confidence: 0.85,
    },
    { type: 'WARNING_ENDED', signal: 'S1_OFF_MEETING_APP', clientEventId: 'e1', endedAt: 1 },
  ]))
  expect(screen.getByRole('status')).toBeEmptyDOMElement()
  expect(notify.show).not.toHaveBeenCalled()
})
