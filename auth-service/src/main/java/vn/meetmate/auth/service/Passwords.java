package vn.meetmate.auth.service;

/**
 * Chính sách mật khẩu V02: từ 8 ký tự, có cả chữ và số. Realm Keycloak chỉ đòi chữ số (digits(1)) và không trùng email
 * (notEmail), nên auth-service kiểm đủ trước khi gọi Keycloak để trả WEAK_PASSWORD (BR-AUTH-03).
 */
public final class Passwords {
    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 128;

    private Passwords() {
    }

    /** @param email email chữ thường của tài khoản; mật khẩu không được trùng email */
    public static boolean acceptable(String password, String email) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            return false;
        }
        boolean letter = password.codePoints().anyMatch(Character::isLetter);
        boolean digit = password.codePoints().anyMatch(Character::isDigit);
        return letter && digit && !password.equalsIgnoreCase(email);
    }
}
