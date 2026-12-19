import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { afterEach } from 'vitest'

// findBy*, waitFor mặc định chờ 1 giây. Chạy song song cả bộ thì màn hình tải query, vẽ lại có lúc chậm hơn thế.
configure({ asyncUtilTimeout: 5_000 })

afterEach(() => {
  cleanup()
})

// jsdom chưa có ResizeObserver; Radix (Checkbox, Switch, RadioGroup) gọi nó để đo kích thước phần tử.
if (!('ResizeObserver' in globalThis)) {
  globalThis.ResizeObserver = class {
    observe() {}
    unobserve() {}
    disconnect() {}
  }
}
