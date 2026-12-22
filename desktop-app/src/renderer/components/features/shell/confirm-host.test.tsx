import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { ConfirmHost } from './confirm-host'
import { confirmer } from '@/lib/confirmer'

const options = { title: 'Rời nhóm A?', confirmLabel: 'Rời nhóm', destructive: true }

describe('ConfirmHost', () => {
  it.each([['Rời nhóm', true], ['Để sau', false]])('bấm "%s" thì trả %s và đóng hộp', async (button, expected) => {
    render(<ConfirmHost />)
    let answer!: Promise<boolean>
    act(() => { answer = confirmer.ask('Bạn mất quyền xem dữ liệu.', options) })
    expect(screen.getByRole('dialog', { name: 'Rời nhóm A?' })).toHaveTextContent('Bạn mất quyền xem dữ liệu.')
    await userEvent.click(screen.getByRole('button', { name: button }))
    await expect(answer).resolves.toBe(expected)
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('nhấn Esc thì coi như không đồng ý', async () => {
    render(<ConfirmHost />)
    let answer!: Promise<boolean>
    act(() => { answer = confirmer.ask('Bạn mất quyền xem dữ liệu.', options) })
    await userEvent.keyboard('{Escape}')
    await expect(answer).resolves.toBe(false)
  })

  it('chưa có nơi hiện hộp thì không đồng ý', async () => {
    await expect(confirmer.ask('Bạn mất quyền xem dữ liệu.', options)).resolves.toBe(false)
  })
})
