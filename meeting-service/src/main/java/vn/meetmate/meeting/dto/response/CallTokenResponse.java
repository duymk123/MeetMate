package vn.meetmate.meeting.dto.response;

import java.time.Instant;

/**
 * CallToken trong OpenAPI: desktop nối thẳng tới url bằng token.
 *
 * @param expiresAt hạn để bắt đầu nối. Cuộc gọi đang chạy không bị ngắt khi quá hạn
 */
public record CallTokenResponse(String url, String token, Instant expiresAt) {

    /** Không in token khi bị ghi log (P13). */
    @Override
    public String toString() {
        return "CallTokenResponse[expiresAt=" + expiresAt + "]";
    }
}
