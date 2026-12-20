import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './app/app'
import { bootstrapSession } from './lib/auth/session-actions'
import { listenForLinks } from './lib/deep-links'
import { bindFocusToSession } from './lib/focus/monitor'
import { bindRealtimeToSession } from './lib/realtime/connection'
import './globals.css'

const container = document.getElementById('root')
if (!container) throw new Error('index.html thiếu phần tử #root')

// Nghe link:open trước khi vẽ: main gửi link mở app ngay khi trang tải xong.
listenForLinks()
// Hỏi main phiên đã lưu trong lúc vẽ màn hình chờ (UC-AUTH-02 A1).
void bootstrapSession()
// Mở STOMP sau đăng nhập, đóng khi đăng xuất (mục "Realtime" của desktop.md).
bindRealtimeToSession()
// Gửi nốt cảnh báo tập trung lần trước, ngừng giám sát khi đăng xuất (UC-FOCUS-02).
bindFocusToSession()

createRoot(container).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
