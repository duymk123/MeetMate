import { resolve } from 'node:path'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// Hai nhóm test: main, shared, tooling chạy trong Node; renderer chạy trong jsdom với Testing Library.
export default defineConfig({
  test: {
    projects: [
      {
        test: {
          name: 'node',
          environment: 'node',
          include: ['src/main/**/*.test.ts', 'src/shared/**/*.test.ts', 'tooling/**/*.test.ts'],
        },
      },
      {
        plugins: [react()],
        resolve: {
          alias: {
            '@': resolve('src/renderer'),
            '@shared': resolve('src/shared'),
          },
        },
        test: {
          name: 'renderer',
          environment: 'jsdom',
          include: ['src/renderer/**/*.test.{ts,tsx}'],
          setupFiles: ['src/renderer/test/setup.ts'],
          // Test luồng màn hình (user-event qua nhiều bước) chạy riêng khoảng 1 giây, chạy song song cả bộ thì có lúc
          // quá 5 giây mặc định. Mức chờ của findBy*, waitFor đặt trong test/setup.ts.
          testTimeout: 15_000,
        },
      },
    ],
  },
})
