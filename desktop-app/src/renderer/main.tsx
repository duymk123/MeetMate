import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './app/app'
import { bootstrapSession } from './lib/auth/session-actions'
import './globals.css'

const container = document.getElementById('root')
if (!container) throw new Error('index.html thiếu phần tử #root')

// Hỏi main phiên đã lưu trong lúc vẽ màn hình chờ (UC-AUTH-02 A1).
void bootstrapSession()

createRoot(container).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
