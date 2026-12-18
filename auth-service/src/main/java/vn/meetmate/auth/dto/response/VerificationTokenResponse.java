package vn.meetmate.auth.dto.response;

/** VerificationTokenResponse (UC-AUTH-01 bước 5). Token không được log. */
public record VerificationTokenResponse(String verificationToken, long expiresInSeconds) {
    @Override
    public String toString() {
        return "VerificationTokenResponse[expiresInSeconds=" + expiresInSeconds + "]";
    }
}
