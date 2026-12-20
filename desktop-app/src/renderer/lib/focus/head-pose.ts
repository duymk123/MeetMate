// Đổi kết quả Face Landmarker thành thứ bộ đếm S2, S3 cần: có khuôn mặt không, đầu quay bao nhiêu độ (mục
// "S2, S3. Camera" của focus-engine.md). Chạy trong worker; ngoài ba giá trị này không có gì rời worker.

export type HeadPose = {
  facePresent: boolean
  /** Độ quay ngang, 0 là nhìn thẳng camera, dương là quay sang trái của người dùng. */
  yaw: number
  /** Độ ngẩng (dương) hoặc cúi (âm). */
  pitch: number
}

const degrees = (radians: number): number => Math.round((radians * 180) / Math.PI)

/**
 * `matrix`: ma trận 4x4 của khuôn mặt đầu tiên, 16 số xếp theo cột; không có khi không thấy khuôn mặt.
 * Cột thứ ba là hướng mặt, trục z về phía camera. Tính theo hướng mặt nên nghiêng đầu sang vai không bị coi là quay đi.
 */
export function headPose(matrix: ArrayLike<number> | undefined): HeadPose {
  const [x, y, z] = [matrix?.[8], matrix?.[9], matrix?.[10]]
  if (x === undefined || y === undefined || z === undefined) return { facePresent: false, yaw: 0, pitch: 0 }
  return { facePresent: true, yaw: degrees(Math.atan2(x, z)), pitch: degrees(Math.atan2(y, Math.hypot(x, z))) }
}
