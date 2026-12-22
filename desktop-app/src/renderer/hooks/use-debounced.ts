import { useEffect, useState } from 'react'

/** Giá trị sau khi người dùng ngừng gõ `delay` ms, cho ô tìm kiếm. */
export function useDebounced<T>(value: T, delay: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = window.setTimeout(() => setSettled(value), delay)
    return () => window.clearTimeout(timer)
  }, [value, delay])
  return settled
}
