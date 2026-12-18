import { act, renderHook, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { CaptureError, openCapture, type CaptureOptions } from './capture'
import { getPreferredMic, listAudioInputs, setPreferredMic, useMicLevel } from './devices'

vi.mock('./capture', async (importOriginal) => ({
  ...(await importOriginal<typeof import('./capture')>()),
  openCapture: vi.fn(),
}))

const openCaptureMock = vi.mocked(openCapture)

/** Mỗi lần mở mic giả: giữ options để phát mức âm, đếm lần đóng. */
function fakeMics() {
  const opened: { options: CaptureOptions; stop: ReturnType<typeof vi.fn<() => Promise<void>>> }[] = []
  openCaptureMock.mockImplementation(async (options) => {
    const stop = vi.fn(async () => undefined)
    opened.push({ options, stop })
    return { contextSampleRate: 16_000, stop }
  })
  return opened
}

afterEach(() => {
  localStorage.clear()
  vi.unstubAllGlobals()
  openCaptureMock.mockReset()
})

describe('mic đã chọn', () => {
  it('lưu và xóa deviceId trong localStorage', () => {
    expect(getPreferredMic()).toBeNull()
    setPreferredMic('mic-2')
    expect(getPreferredMic()).toBe('mic-2')
    setPreferredMic(null)
    expect(getPreferredMic()).toBeNull()
  })
})

describe('listAudioInputs', () => {
  it('chỉ lấy mic, bỏ thiết bị chưa có id', async () => {
    const devices = [
      { kind: 'audioinput', deviceId: 'default', label: 'Mặc định - Microphone Array' },
      { kind: 'audioinput', deviceId: 'mic-2', label: 'Headset' },
      { kind: 'audiooutput', deviceId: 'spk-1', label: 'Loa' },
      { kind: 'videoinput', deviceId: 'cam-1', label: 'Camera' },
      { kind: 'audioinput', deviceId: '', label: '' },
    ]
    vi.stubGlobal('navigator', { mediaDevices: { enumerateDevices: async () => devices } })
    await expect(listAudioInputs()).resolves.toEqual([
      { deviceId: 'default', label: 'Mặc định - Microphone Array' },
      { deviceId: 'mic-2', label: 'Headset' },
    ])
  })

  it('không có mediaDevices thì trả rỗng', async () => {
    vi.stubGlobal('navigator', {})
    await expect(listAudioInputs()).resolves.toEqual([])
  })
})

describe('useMicLevel', () => {
  it('mở mic đã chọn, báo mức âm, đóng mic khi rời màn hình', async () => {
    const opened = fakeMics()
    const { result, unmount } = renderHook(() => useMicLevel('mic-2'))
    await waitFor(() => expect(result.current.open).toBe(true))
    expect(opened[0]?.options.deviceId).toBe('mic-2')
    expect(opened[0]?.options.onFrame).toBeUndefined()

    act(() => opened[0]?.options.onLevel?.(0.25))
    expect(result.current).toEqual({ level: 0.25, open: true, error: null })

    unmount()
    expect(opened[0]?.stop).toHaveBeenCalledOnce()
  })

  it('đổi mic thì đóng mic cũ, chưa mở xong mic mới thì báo đóng', async () => {
    const opened = fakeMics()
    const { result, rerender } = renderHook(({ id }) => useMicLevel(id), { initialProps: { id: 'mic-1' } })
    await waitFor(() => expect(result.current.open).toBe(true))
    act(() => opened[0]?.options.onLevel?.(0.5))

    rerender({ id: 'mic-2' })
    expect(opened[0]?.stop).toHaveBeenCalledOnce()
    expect(result.current.level).toBe(0)
    await waitFor(() => expect(opened[1]?.options.deviceId).toBe('mic-2'))
    await waitFor(() => expect(result.current.open).toBe(true))
  })

  it('Windows chặn mic thì báo MIC_PERMISSION_DENIED', async () => {
    openCaptureMock.mockRejectedValue(new CaptureError('MIC_PERMISSION_DENIED'))
    const { result } = renderHook(() => useMicLevel(null))
    await waitFor(() => expect(result.current.error).toBe('MIC_PERMISSION_DENIED'))
    expect(result.current.open).toBe(false)
  })

  it('enabled sai thì không mở mic', () => {
    fakeMics()
    const { result } = renderHook(() => useMicLevel(null, false))
    expect(openCaptureMock).not.toHaveBeenCalled()
    expect(result.current).toEqual({ level: 0, open: false, error: null })
  })
})
