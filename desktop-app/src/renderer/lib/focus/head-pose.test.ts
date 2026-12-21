import { expect, it } from 'vitest'
import { headPose } from './head-pose'

/** Ma trận 4x4 xếp theo cột của đầu quay `yaw` độ rồi ngẩng `pitch` độ, nghiêng sang vai `roll` độ. */
function face({ yaw = 0, pitch = 0, roll = 0 }): number[] {
  const [y, p, r] = [yaw, pitch, roll].map((value) => (value * Math.PI) / 180) as [number, number, number]
  const multiply = (a: number[][], b: number[][]) => a.map((row) => [0, 1, 2].map((j) => row.reduce((sum, v, k) => sum + v * b[k]![j]!, 0)))
  const turn = [[Math.cos(y), 0, Math.sin(y)], [0, 1, 0], [-Math.sin(y), 0, Math.cos(y)]]
  const nod = [[1, 0, 0], [0, Math.cos(p), Math.sin(p)], [0, -Math.sin(p), Math.cos(p)]]
  const tilt = [[Math.cos(r), -Math.sin(r), 0], [Math.sin(r), Math.cos(r), 0], [0, 0, 1]]
  const m = multiply(multiply(turn, nod), tilt)
  return [0, 1, 2].flatMap((column) => [...m.map((row) => row[column]!), 0]).concat([2, 5, -60, 1])
}

it('không có ma trận là không thấy khuôn mặt', () => {
  expect(headPose(undefined)).toEqual({ facePresent: false, yaw: 0, pitch: 0 })
})

it.each([
  [{}, 0, 0],
  [{ yaw: 40 }, 40, 0],
  [{ yaw: -40 }, -40, 0],
  [{ pitch: 30 }, 0, 30],
  [{ pitch: -30 }, 0, -30],
  [{ yaw: 50, pitch: -20 }, 50, -20],
  [{ yaw: 120 }, 120, 0],
])('%o: quay ngang %i độ, ngẩng %i độ', (pose, yaw, pitch) => {
  const seen = headPose(face(pose))
  expect(seen.facePresent).toBe(true)
  expect(seen.yaw).toBeCloseTo(yaw)
  expect(seen.pitch).toBeCloseTo(pitch)
})

it('nghiêng đầu sang vai vẫn là nhìn thẳng', () => {
  const { yaw, pitch } = headPose(face({ roll: 45 }))
  expect([Math.abs(yaw), Math.abs(pitch)]).toEqual([0, 0])
})

it('ma trận MediaPipe trả cho ảnh chân dung chụp thẳng', () => {
  // Đo bằng face_landmarker.task trên ảnh mẫu portrait.jpg của MediaPipe.
  const matrix = [0.999, 0.012, -0.038, 0, -0.009, 0.996, 0.089, 0, 0.039, -0.089, 0.995, 0, -0.459, 22.971, -66.422, 1]
  expect(headPose(matrix)).toEqual({ facePresent: true, yaw: 2, pitch: -5 })
})
