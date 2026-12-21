import { createHash } from 'node:crypto'
import { readdirSync, readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { dirname, join } from 'node:path'
import { expect, it } from 'vitest'

// MediaPipe từ bản 1.0.0 tự gửi số liệu sử dụng về Google (mục "Privacy Notice" trong README của gói). Giám sát bằng
// camera chạy hoàn toàn trên máy (BR-FOCUS-01, P14), nên giữ bản cuối cùng chưa có phần đó.

const folder = dirname(createRequire(import.meta.url).resolve('@mediapipe/tasks-vision'))

it('MediaPipe ghim đúng một phiên bản, không có địa chỉ gửi số liệu về Google', () => {
  const manifest = JSON.parse(readFileSync('package.json', 'utf8')) as { devDependencies: Record<string, string> }
  expect(manifest.devDependencies['@mediapipe/tasks-vision']).toBe('0.10.35')
  const scripts = [
    join(folder, 'vision_bundle.mjs'),
    ...readdirSync(join(folder, 'wasm')).map((name) => join(folder, 'wasm', name)),
  ]
  expect(scripts.length).toBeGreaterThan(2)
  // Chỉ bắt URL đầy đủ: `type.googleapis.com/...` là tên kiểu dữ liệu protobuf, không phải địa chỉ.
  for (const path of scripts) expect(readFileSync(path, 'latin1'), path).not.toMatch(/https?:\/\/[\w.-]*(google|gstatic)/)
})

it('model nhận diện khuôn mặt đúng bản ghi trong resources/README.md', () => {
  const hash = createHash('sha256').update(readFileSync('resources/face_landmarker.task')).digest('hex')
  expect(readFileSync('resources/README.md', 'utf8')).toContain(hash)
})
