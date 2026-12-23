import { expect, it } from 'vitest'
import { createScreenGate } from './screen-gate'

it('trả đúng màn hình đã chọn, một lần trong lượt', () => {
  let now = 0
  const gate = createScreenGate(() => now, 10_000)
  expect(gate.take()).toBeNull()
  gate.allow('1')
  gate.allow('2')
  now = 9_999
  expect(gate.isOpen()).toBe(true)
  expect(gate.take()).toBe('2')
  expect(gate.isOpen()).toBe(false)
  expect(gate.take()).toBeNull()
})

it('hết lượt thì từ chối', () => {
  let now = 0
  const gate = createScreenGate(() => now, 10_000)
  gate.allow('1')
  now = 10_000
  expect(gate.isOpen()).toBe(false)
  expect(gate.take()).toBeNull()
})
