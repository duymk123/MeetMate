package vn.meetmate.auth.dto.response;

/** ResetTokenResponse (UC-AUTH-04 bước 4). Token không được log. */
public record ResetTokenResponse(String resetToken, long expiresInSeconds) {
    @Override
    public String toString() {
        return "ResetTokenResponse[expiresInSeconds=" + expiresInSeconds + "]";
    }
}
