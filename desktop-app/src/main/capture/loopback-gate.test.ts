import { describe, expect, it } from 'vitest'
import { createLoopbackGate } from './loopback-gate'

describe('createLoopbackGate', () => {
  it('chưa cho phép thì đóng', () => {
    const gate = createLoopbackGate(() => 0)
    expect(gate.isOpen()).toBe(false)
    expect(gate.take()).toBe(false)
  })

  it('cho phép đúng một lần trong lượt', () => {
    let now = 1_000
    const gate = createLoopbackGate(() => now, 10_000)
    gate.allow()
    now += 9_999
    expect(gate.isOpen()).toBe(true)
    expect(gate.isOpen()).toBe(true)
    expect(gate.take()).toBe(true)
    expect(gate.isOpen()).toBe(false)
    expect(gate.take()).toBe(false)
  })

  it('hết lượt thì từ chối', () => {
    let now = 0
    const gate = createLoopbackGate(() => now, 10_000)
    gate.allow()
    now = 10_000
    expect(gate.isOpen()).toBe(false)
    expect(gate.take()).toBe(false)
  })
})
