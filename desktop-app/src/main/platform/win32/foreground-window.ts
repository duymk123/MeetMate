// Đọc cửa sổ đang mở bằng Win32 API qua koffi (C09, mục "Thành phần" của focus-engine.md). koffi có sẵn bản dựng cho
// Node-API nên không phải build lại theo phiên bản Electron.

import type { ForegroundReader } from '../../monitor/app-classifier'

const PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
const MAX_TITLE_CHARS = 1024
const MAX_PATH_CHARS = 32_768

const decode = (buffer: Uint16Array, length: number): string =>
  Buffer.from(buffer.buffer, buffer.byteOffset, length * 2).toString('utf16le')

/** Ném lỗi khi máy không nạp được koffi hay user32, kernel32. */
export async function loadForegroundReader(ownPid: number): Promise<ForegroundReader> {
  const { default: koffi } = await import('koffi')
  const user32 = koffi.load('user32.dll')
  const kernel32 = koffi.load('kernel32.dll')
  const getForegroundWindow = user32.func('void* __stdcall GetForegroundWindow()')
  const getWindowText = user32.func('int __stdcall GetWindowTextW(void*, _Out_ uint16_t*, int)')
  const getWindowPid = user32.func('uint32_t __stdcall GetWindowThreadProcessId(void*, _Out_ uint32_t*)')
  const openProcess = kernel32.func('void* __stdcall OpenProcess(uint32_t, bool, uint32_t)')
  const queryImageName = kernel32.func(
    'bool __stdcall QueryFullProcessImageNameW(void*, uint32_t, _Out_ uint16_t*, _Inout_ uint32_t*)',
  )
  const closeHandle = kernel32.func('bool __stdcall CloseHandle(void*)')
  // Dùng lại bộ đệm: mỗi 2 giây đọc một lần, và không để tiêu đề cũ nằm rải rác trong bộ nhớ.
  const title = new Uint16Array(MAX_TITLE_CHARS)
  const path = new Uint16Array(MAX_PATH_CHARS)

  /** Chỉ lấy tên file: đường dẫn đầy đủ có thể có tên người dùng Windows. */
  function processNameOf(pid: number): string | null {
    const handle: unknown = openProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
    if (!handle) return null
    try {
      const length = [MAX_PATH_CHARS]
      if (!queryImageName(handle, 0, path, length)) return null
      return decode(path, length[0] ?? 0).split('\\').pop() || null
    } finally {
      closeHandle(handle)
    }
  }

  return () => {
    const window: unknown = getForegroundWindow()
    if (!window) return null
    const pid = [0]
    // Cửa sổ vừa đóng giữa hai lời gọi: coi như không có cửa sổ.
    if (!getWindowPid(window, pid) || !pid[0]) return null
    if (pid[0] === ownPid) return { own: true, processName: null, title: '' }
    const length: number = getWindowText(window, title, MAX_TITLE_CHARS)
    return { own: false, processName: processNameOf(pid[0]), title: decode(title, length) }
  }
}
