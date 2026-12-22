import { resolve } from 'node:path'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'electron-vite'
import type { Plugin } from 'vite'
import { version } from './package.json'
import { buildCsp, DEFAULT_API_BASE_URL, DEFAULT_WS_BASE_URL, resolveBackendOrigins } from './tooling/csp'

const DEV_SERVER_PORT = 5173
const CSP_PLACEHOLDER = '__MEETMATE_CSP__'

/** Thay chỗ giữ CSP trong index.html bằng chính sách tính lúc build. */
function cspPlugin(policy: string): Plugin {
  return {
    name: 'meetmate-csp',
    transformIndexHtml: {
      order: 'pre',
      handler(html) {
        if (!html.includes(CSP_PLACEHOLDER)) throw new Error(`index.html thiếu ${CSP_PLACEHOLDER} trong thẻ meta CSP`)
        return html.replace(CSP_PLACEHOLDER, policy)
      },
    },
  }
}

// Biến VITE_* đọc từ .env ở gốc repo, chung một file với các service (.env.sample, docs/local-development.md).
// Renderer chỉ nhận biến có tiền tố VITE_, các secret khác trong file không lọt vào bản build.
const ENV_DIR = resolve('..')

export default defineConfig(({ command, mode }) => {
  const env = loadEnv(mode, ENV_DIR, 'VITE_')
  const origins = resolveBackendOrigins(env)
  // Renderer đọc cùng giá trị qua import.meta.env (Vite nhận biến VITE_* có sẵn trong process.env),
  // nên CSP và api client không lệch nhau khi thiếu file .env.
  process.env.VITE_API_BASE_URL ??= env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL
  process.env.VITE_WS_BASE_URL ??= env.VITE_WS_BASE_URL || DEFAULT_WS_BASE_URL

  process.env.VITE_APP_VERSION = version

  const csp = buildCsp({
    ...origins,
    devServerOrigin: command === 'serve' ? `http://localhost:${DEV_SERVER_PORT}` : undefined,
  })

  return {
    main: {
      define: {
        // Main gọi /auth/desktop/* tới cùng Gateway với renderer (C08).
        __MEETMATE_API_BASE_URL__: JSON.stringify(process.env.VITE_API_BASE_URL),
        // Bộ lọc mạng của main cho đúng các địa chỉ CSP cho.
        __MEETMATE_BACKEND_ORIGINS__: JSON.stringify(Object.values(origins)),
      },
    },
    preload: {},
    renderer: {
      envDir: ENV_DIR,
      resolve: {
        alias: {
          '@': resolve('src/renderer'),
          '@shared': resolve('src/shared'),
        },
      },
      server: { host: 'localhost', port: DEV_SERVER_PORT, strictPort: true },
      // MediaPipe nạp file WASM bằng import(), chỉ chạy trong worker dạng ES module.
      worker: { format: 'es' },
      plugins: [react(), tailwindcss(), cspPlugin(csp)],
    },
  }
})
