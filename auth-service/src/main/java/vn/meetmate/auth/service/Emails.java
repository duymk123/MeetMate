package vn.meetmate.auth.service;

import java.util.Locale;

/** Email là định danh đăng nhập, không phân biệt hoa thường, lưu dạng chữ thường (BR-AUTH-02). */
public final class Emails {
    private Emails() {
    }

    public static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
