package vn.meetmate.auth.repository;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bảng otp_challenges (docs/database/auth, máy trạng thái PENDING, VERIFIED, CONSUMED, EXPIRED, SUPERSEDED, LOCKED).
 * Mỗi email và mục đích chỉ có một dòng PENDING hoặc VERIFIED (uk_otp_challenges_active). Mọi chuyển trạng thái có
 * điều kiện trạng thái cũ, trả số dòng đổi để bên gọi biết có request khác chen vào.
 */
@Repository
public class OtpChallengeQueries {
    private static final String COLUMNS = """
            id, purpose, email, otp_hash, status, failed_attempts, expires_at, token_expires_at, created_at
            """;
    private static final RowMapper<Challenge> CHALLENGE = (row, index) -> new Challenge(
            UUID.fromString(row.getString("id")), row.getString("purpose"), row.getString("email"),
            row.getString("otp_hash"), row.getString("status"), row.getInt("failed_attempts"),
            DbTime.instant(row, "expires_at"), DbTime.instant(row, "token_expires_at"),
            DbTime.instant(row, "created_at"));

    private final NamedParameterJdbcTemplate jdbc;

    public OtpChallengeQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Thời điểm tạo các lần gửi từ since đến nay, cũ trước (giới hạn gửi của V01). */
    public List<Instant> sentSince(String purpose, String email, Instant since) {
        return jdbc.query("""
                        SELECT created_at FROM otp_challenges
                        WHERE email = :email AND purpose = :purpose AND created_at > :since ORDER BY created_at
                        """, new MapSqlParameterSource().addValue("email", email).addValue("purpose", purpose)
                        .addValue("since", DbTime.utc(since)),
                (row, index) -> DbTime.instant(row, "created_at"));
    }

    /** Lần gửi gần nhất của email và mục đích, bất kể trạng thái. */
    public Optional<Challenge> latest(String purpose, String email) {
        return jdbc.query("SELECT " + COLUMNS + """
                         FROM otp_challenges WHERE email = :email AND purpose = :purpose
                        ORDER BY created_at DESC LIMIT 1
                        """, Map.of("email", email, "purpose", purpose), CHALLENGE).stream().findFirst();
    }

    /** Gửi mã mới: challenge còn dùng được của cùng email và mục đích sang SUPERSEDED. */
    public void supersedeActive(String purpose, String email) {
        jdbc.update("""
                UPDATE otp_challenges SET status = 'SUPERSEDED'
                WHERE email = :email AND purpose = :purpose AND status IN ('PENDING', 'VERIFIED')
                """, Map.of("email", email, "purpose", purpose));
    }

    public void insert(UUID id, String purpose, String email, String otpHash, Instant expiresAt, Instant createdAt) {
        jdbc.update("""
                INSERT INTO otp_challenges (id, purpose, email, otp_hash, status, failed_attempts, expires_at, created_at)
                VALUES (:id, :purpose, :email, :otpHash, 'PENDING', 0, :expiresAt, :createdAt)
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("purpose", purpose)
                .addValue("email", email).addValue("otpHash", otpHash).addValue("expiresAt", DbTime.utc(expiresAt))
                .addValue("createdAt", DbTime.utc(createdAt)));
    }

    /** SMTP không gửi được: lần gửi này không tính vào giới hạn (UC-AUTH-01 E8). */
    public void delete(UUID id) {
        jdbc.update("DELETE FROM otp_challenges WHERE id = :id", Map.of("id", id.toString()));
    }

    /**
     * Một lần nhập sai. Lần sai thứ maxAttempts thì sang LOCKED. status đặt trước failed_attempts để MySQL (gán từ trái
     * sang phải) và H2 cùng đọc giá trị cũ.
     */
    public int recordFailure(UUID id, int maxAttempts) {
        return jdbc.update("""
                UPDATE otp_challenges
                SET status = CASE WHEN failed_attempts + 1 >= :max THEN 'LOCKED' ELSE status END,
                    failed_attempts = failed_attempts + 1
                WHERE id = :id AND status = 'PENDING'
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("max", maxAttempts));
    }

    public int markExpired(UUID id) {
        return jdbc.update("""
                UPDATE otp_challenges SET status = 'EXPIRED' WHERE id = :id AND status IN ('PENDING', 'VERIFIED')
                """, Map.of("id", id.toString()));
    }

    public int markVerified(UUID id, String tokenHash, Instant verifiedAt, Instant tokenExpiresAt) {
        return jdbc.update("""
                UPDATE otp_challenges SET status = 'VERIFIED', verified_at = :verifiedAt, token_hash = :tokenHash,
                    token_expires_at = :tokenExpiresAt
                WHERE id = :id AND status = 'PENDING'
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("tokenHash", tokenHash)
                .addValue("verifiedAt", DbTime.utc(verifiedAt)).addValue("tokenExpiresAt", DbTime.utc(tokenExpiresAt)));
    }

    public Optional<Challenge> findByTokenHash(String tokenHash) {
        return jdbc.query("SELECT " + COLUMNS + " FROM otp_challenges WHERE token_hash = :tokenHash",
                Map.of("tokenHash", tokenHash), CHALLENGE).stream().findFirst();
    }

    /** Token đã dùng để đăng ký hoặc đặt lại mật khẩu. Trả 0 khi request khác đã dùng trước. */
    public int markConsumed(UUID id, Instant at) {
        return jdbc.update("""
                UPDATE otp_challenges SET status = 'CONSUMED', consumed_at = :at WHERE id = :id AND status = 'VERIFIED'
                """, new MapSqlParameterSource().addValue("id", id.toString()).addValue("at", DbTime.utc(at)));
    }

    /** Xóa OTP đã hết hạn quá một ngày (docs/database/README.md, mục "Thời gian lưu và dọn dữ liệu"). */
    public int deleteExpiredBefore(Instant before) {
        return jdbc.update("""
                DELETE FROM otp_challenges
                WHERE expires_at < :before AND (token_expires_at IS NULL OR token_expires_at < :before)
                """, Map.of("before", DbTime.utc(before)));
    }

    /** Một dòng otp_challenges. tokenExpiresAt null khi chưa xác minh. */
    public record Challenge(UUID id, String purpose, String email, String otpHash, String status, int failedAttempts,
                            Instant expiresAt, Instant tokenExpiresAt, Instant createdAt) {
    }
}
