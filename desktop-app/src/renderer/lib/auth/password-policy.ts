// Chính sách mật khẩu V02 (docs/use-cases/README.md): từ 8 ký tự, có cả chữ và số. Desktop kiểm để báo sớm;
// auth-service kiểm lại và trả WEAK_PASSWORD (BR-AUTH-03), kể cả khi mật khẩu trùng email.

export const PASSWORD_MIN = 8
export const PASSWORD_MAX = 128
export const PASSWORD_HINT = 'Từ 8 ký tự, có cả chữ và số.'

/** Câu báo lỗi theo V02, `null` khi mật khẩu dùng được. */
export function passwordProblem(password: string): string | null {
  if (password.length < PASSWORD_MIN) return 'Mật khẩu cần ít nhất 8 ký tự.'
  if (password.length > PASSWORD_MAX) return 'Mật khẩu tối đa 128 ký tự.'
  if (!/\p{L}/u.test(password) || !/\p{Nd}/u.test(password)) return 'Mật khẩu cần có cả chữ và số.'
  return null
}
