import { useCallback, useEffect, useState } from 'react'
import { CaptureError, openCapture, type Capture, type CaptureErrorCode } from './capture'

// Chọn mic và kiểm mức âm thanh ở phòng chờ SCR-10 (UC-MEET-05 bước 1, dòng "Kiểm thiết bị" mục "Thu âm" của
// desktop.md). Mic đã chọn lưu `deviceId` trong localStorage (mục "Lưu trên máy"); `deviceId` do Chromium sinh riêng
// cho app, không phải tên thiết bị. Không lưu audio.

const PREFERRED_MIC_KEY = 'meetmate.audio.inputDeviceId'

export interface AudioInput {
  deviceId: string
  /** Rỗng trước khi người dùng cho phép mic lần đầu; giao diện tự đặt tên tạm. */
  label: string
}

export function getPreferredMic(): string | null {
  try {
    return localStorage.getItem(PREFERRED_MIC_KEY)
  } catch {
    return null
  }
}

/** `null`: dùng mic mặc định của Windows. */
export function setPreferredMic(deviceId: string | null): void {
  try {
    if (deviceId) localStorage.setItem(PREFERRED_MIC_KEY, deviceId)
    else localStorage.removeItem(PREFERRED_MIC_KEY)
  } catch {
    // localStorage bị chặn: lần sau dùng mic mặc định.
  }
}

export async function listAudioInputs(): Promise<AudioInput[]> {
  if (!navigator.mediaDevices?.enumerateDevices) return []
  const devices = await navigator.mediaDevices.enumerateDevices()
  return devices
    .filter((device) => device.kind === 'audioinput' && device.deviceId !== '')
    .map((device) => ({ deviceId: device.deviceId, label: device.label }))
}

/**
 * Danh sách mic, tự cập nhật khi cắm, rút thiết bị. Tên mic chỉ có sau khi người dùng cho phép mic: gọi `refresh()`
 * khi useMicLevel báo `open`.
 */
export function useAudioInputs(): { inputs: AudioInput[]; refresh(): void } {
  const [inputs, setInputs] = useState<AudioInput[]>([])
  const refresh = useCallback(() => {
    listAudioInputs()
      .then(setInputs)
      .catch(() => setInputs([]))
  }, [])
  useEffect(() => {
    refresh()
    const devices = navigator.mediaDevices
    devices?.addEventListener?.('devicechange', refresh)
    return () => devices?.removeEventListener?.('devicechange', refresh)
  }, [refresh])
  return { inputs, refresh }
}

export interface MicLevel {
  /** RMS 0 đến 1, mỗi 50 ms. Dùng với MicLevelMeter. */
  level: number
  /** Đã mở được mic. */
  open: boolean
  /** Không mở được mic: MIC_PERMISSION_DENIED thì hướng dẫn mở cài đặt quyền mic của Windows (UC-MEET-05 E5). */
  error: CaptureErrorCode | null
}

const CLOSED: MicLevel = { level: 0, open: false, error: null }

/**
 * Mở mic để đo mức âm thanh, không gửi đi đâu. Đóng mic khi rời màn hình, đổi mic hoặc `enabled` sai. Không dùng
 * cùng lúc với phiên audio của phòng họp: phiên đó tự mở mic.
 */
export function useMicLevel(deviceId: string | null, enabled = true): MicLevel {
  const key = deviceId ?? ''
  const [state, setState] = useState<{ key: string; value: MicLevel } | null>(null)

  useEffect(() => {
    if (!enabled) return
    let cancelled = false
    let capture: Capture | null = null
    openCapture({
      deviceId,
      onLevel: (level) => {
        if (!cancelled) setState({ key, value: { level, open: true, error: null } })
      },
    })
      .then((opened) => {
        if (cancelled) {
          void opened.stop()
          return
        }
        capture = opened
        setState({ key, value: { level: 0, open: true, error: null } })
      })
      .catch((error: unknown) => {
        if (cancelled) return
        const code = error instanceof CaptureError ? error.code : 'AUDIO_UNAVAILABLE'
        setState({ key, value: { level: 0, open: false, error: code } })
      })
    return () => {
      cancelled = true
      void capture?.stop()
    }
  }, [deviceId, key, enabled])

  return enabled && state?.key === key ? state.value : CLOSED
}
