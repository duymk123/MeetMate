import { act, renderHook } from '@testing-library/react'
import { toast } from 'sonner'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/lib/api/errors'
import { useAction } from './use-api'

vi.mock('sonner', () => ({ toast: { error: vi.fn() } }))

afterEach(() => {
  vi.clearAllMocks()
})

describe('useAction', () => {
  it('bấm đúp khi đang chạy thì thao tác chỉ chạy một lần', async () => {
    const { result } = renderHook(() => useAction())
    let finish: (value: string) => void = () => undefined
    const action = vi.fn(() => new Promise<string>((resolve) => (finish = resolve)))
    let first: Promise<string | undefined> = Promise.resolve(undefined)
    let second: Promise<string | undefined> = Promise.resolve(undefined)
    act(() => {
      first = result.current.run(action)
      second = result.current.run(action)
    })
    expect(result.current.busy).toBe(true)
    await act(async () => {
      finish('xong')
      expect(await first).toBe('xong')
    })
    expect(await second).toBeUndefined()
    expect(action).toHaveBeenCalledTimes(1)
    expect(result.current.busy).toBe(false)
  })

  it('lỗi thì báo bằng toast theo code, mở khóa nút', async () => {
    const { result } = renderHook(() => useAction())
    const onSuccess = vi.fn()
    await act(async () => {
      await result.current.run(async () => {
        throw new ApiError({ code: 'NETWORK_ERROR', status: 0 })
      }, onSuccess)
    })
    expect(toast.error).toHaveBeenCalledWith('Không kết nối được máy chủ. Hãy kiểm tra mạng và thử lại.')
    expect(onSuccess).not.toHaveBeenCalled()
    expect(result.current.busy).toBe(false)
  })
})
