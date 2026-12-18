import { describe, expect, it } from 'vitest'
import { loginParamsSchema, registerParamsSchema } from './ipc-schemas'

describe('loginParamsSchema (auth:login)', () => {
  const valid = { email: 'ha@example.com', password: 'matkhau123', remember: true }

  it('nhận tham số đúng LoginRequest kèm ô giữ đăng nhập', () => {
    expect(loginParamsSchema.parse(valid)).toEqual(valid)
  })

  it('từ chối email sai định dạng hoặc dài quá 254 ký tự', () => {
    expect(loginParamsSchema.safeParse({ ...valid, email: 'khong-phai-email' }).success).toBe(false)
    expect(loginParamsSchema.safeParse({ ...valid, email: `${'a'.repeat(245)}@example.com` }).success).toBe(false)
  })

  it('từ chối mật khẩu dài quá 128 ký tự', () => {
    expect(loginParamsSchema.safeParse({ ...valid, password: 'x'.repeat(129) }).success).toBe(false)
  })

  it('từ chối thiếu trường, sai kiểu, hoặc thêm trường ngoài hợp đồng', () => {
    expect(loginParamsSchema.safeParse({ email: valid.email, password: valid.password }).success).toBe(false)
    expect(loginParamsSchema.safeParse({ ...valid, remember: 'true' }).success).toBe(false)
    expect(loginParamsSchema.safeParse({ ...valid, role: 'ADMIN' }).success).toBe(false)
    expect(loginParamsSchema.safeParse(null).success).toBe(false)
  })
})

describe('registerParamsSchema (auth:register)', () => {
  const valid = { verificationToken: 'v-1', fullName: 'Lê Thu Hà', displayName: 'Hà', password: 'matkhau123' }

  it('nhận RegisterRequest, bỏ khoảng trắng hai đầu của tên, tên hiển thị không bắt buộc', () => {
    expect(registerParamsSchema.parse({ ...valid, fullName: '  Lê Thu Hà ' })).toEqual(valid)
    expect(registerParamsSchema.parse({ ...valid, displayName: undefined })).toEqual({ ...valid, displayName: undefined })
  })

  it('từ chối tên sai độ dài, thiếu token, hoặc thêm trường ngoài hợp đồng', () => {
    expect(registerParamsSchema.safeParse({ ...valid, fullName: ' A ' }).success).toBe(false)
    expect(registerParamsSchema.safeParse({ ...valid, fullName: 'x'.repeat(101) }).success).toBe(false)
    expect(registerParamsSchema.safeParse({ ...valid, displayName: 'x'.repeat(51) }).success).toBe(false)
    expect(registerParamsSchema.safeParse({ ...valid, verificationToken: '' }).success).toBe(false)
    expect(registerParamsSchema.safeParse({ ...valid, email: 'ha@example.com' }).success).toBe(false)
  })
})
