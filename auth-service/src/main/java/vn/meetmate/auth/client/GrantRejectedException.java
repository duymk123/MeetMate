package vn.meetmate.auth.client;

/**
 * Keycloak trả invalid_grant: sai mật khẩu, tài khoản bị khóa, refresh token hết hạn, đã dùng hoặc phiên đã kết
 * thúc. Service quyết định mã lỗi trả cho client. description là error_description của Keycloak, không chứa token.
 */
public class GrantRejectedException extends RuntimeException {
    private final String description;

    public GrantRejectedException(String description) {
        super("Keycloak rejected the grant", null, false, false);
        this.description = description == null ? "" : description;
    }

    public String description() {
        return description;
    }

    /** Keycloak từ chối vì tài khoản bị tắt (enabled = false). */
    public boolean userDisabled() {
        return description.equalsIgnoreCase("User disabled") || description.equalsIgnoreCase("Account disabled");
    }
}
