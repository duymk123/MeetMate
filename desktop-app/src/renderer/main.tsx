import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './app/app'
import './globals.css'

const container = document.getElementById('root')
if (!container) throw new Error('index.html thiếu phần tử #root')

createRoot(container).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
