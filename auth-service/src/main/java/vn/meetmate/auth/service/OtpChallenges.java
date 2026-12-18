package vn.meetmate.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.repository.OtpChallengeQueries;
import vn.meetmate.auth.repository.OtpChallengeQueries.Challenge;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OTP dùng chung cho đăng ký (UC-AUTH-01) và đặt lại mật khẩu (UC-AUTH-04), theo V01 và BR-AUTH-04: 6 chữ số, hiệu lực
 * 5 phút, sai tối đa 5 lần, gửi lại sau 60 giây, tối đa 5 lần gửi mỗi giờ cho một email và mục đích. Chỉ lưu
 * SHA-256(otp + id). OTP đúng thì cấp token ngẫu nhiên hiệu lực 15 phút, chỉ lưu SHA-256 của token.
 * Lần nhập sai được ghi ngay (không chung transaction với lỗi trả về), để đếm đúng số lần còn lại.
 */
@Component
public class OtpChallenges {
    public static final Duration OTP_TTL = Duration.ofMinutes(5);
    public static final Duration RESEND_AFTER = Duration.ofSeconds(60);
    public static final Duration TOKEN_TTL = Duration.ofMinutes(15);
    public static final int MAX_ATTEMPTS = 5;
    public static final int MAX_SENDS_PER_HOUR = 5;
    public static final OtpSentResponse SENT = new OtpSentResponse(OTP_TTL.toSeconds(), RESEND_AFTER.toSeconds());
    private static final Duration SEND_WINDOW = Duration.ofHours(1);
    /** docs/database/README.md, mục "Thời gian lưu và dọn dữ liệu": xóa OTP một ngày sau khi hết hạn. */
    private static final Duration RETENTION = Duration.ofDays(1);
    private static final Logger log = LoggerFactory.getLogger(OtpChallenges.class);

    private final OtpChallengeQueries challenges;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public OtpChallenges(OtpChallengeQueries challenges, PlatformTransactionManager manager, Clock clock) {
        this.challenges = challenges;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }

    /**
     * Tạo OTP mới, challenge cũ của cùng email và mục đích sang SUPERSEDED (UC-AUTH-01 A1). Đã commit khi trả về, bên
     * gọi gửi email sau đó; gửi lỗi thì gọi {@link #discard}.
     */
    public Issued issue(OtpPurpose purpose, String email) {
        Instant now = clock.instant();
        checkSendLimits(purpose, email, now);
        UUID id = UUID.randomUUID();
        String otp = "%06d".formatted(random.nextInt(1_000_000));
        try {
            tx.executeWithoutResult(status -> {
                challenges.supersedeActive(purpose.name(), email);
                challenges.insert(id, purpose.name(), email, Hashes.sha256Hex(otp + id), now.plus(OTP_TTL), now);
            });
        } catch (DuplicateKeyException concurrent) {
            // Hai yêu cầu gửi cùng lúc cho một email: yêu cầu kia đã giữ chỗ challenge còn dùng được.
            throw rateLimited(RESEND_AFTER.toSeconds());
        }
        return new Issued(id, otp);
    }

    /** Email OTP không gửi được: xóa challenge để lần gửi này không tính vào giới hạn (UC-AUTH-01 E8). */
    public void discard(UUID id) {
        challenges.delete(id);
    }

    /** Kiểm OTP (UC-AUTH-01 bước 5, UC-AUTH-04 bước 4). Đúng thì trả token gốc, chỉ có ở response này. */
    public String verify(OtpPurpose purpose, String email, String otp) {
        Instant now = clock.instant();
        Challenge challenge = challenges.latest(purpose.name(), email)
                .orElseThrow(OtpChallenges::expired);
        switch (challenge.status()) {
            case "PENDING" -> {
            }
            case "LOCKED" -> throw attemptsExceeded();
            default -> throw expired();
        }
        if (!challenge.expiresAt().isAfter(now)) {
            challenges.markExpired(challenge.id());
            throw expired();
        }
        if (!Hashes.same(challenge.otpHash(), Hashes.sha256Hex(otp + challenge.id()))) {
            throw wrongOtp(challenge);
        }
        String token = newToken();
        if (challenges.markVerified(challenge.id(), Hashes.sha256Hex(token), now, now.plus(TOKEN_TTL)) == 0) {
            throw expired();
        }
        return token;
    }

    /**
     * Challenge VERIFIED của token, còn hạn (UC-AUTH-01 bước 7, UC-AUTH-04 bước 6). Chưa đánh dấu đã dùng: bên gọi
     * gọi {@link #consume} trong transaction ghi kết quả.
     */
    public Challenge redeem(OtpPurpose purpose, String token) {
        Challenge challenge = challenges.findByTokenHash(Hashes.sha256Hex(token))
                .filter(found -> found.purpose().equals(purpose.name()) && found.status().equals("VERIFIED"))
                .orElseThrow(OtpChallenges::verificationExpired);
        if (!challenge.tokenExpiresAt().isAfter(clock.instant())) {
            challenges.markExpired(challenge.id());
            throw verificationExpired();
        }
        return challenge;
    }

    /** VERIFIED sang CONSUMED. Request khác đã dùng token trước thì ném VERIFICATION_EXPIRED để rollback. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void consume(Challenge challenge, Instant at) {
        if (challenges.markConsumed(challenge.id(), at) == 0) {
            throw verificationExpired();
        }
    }

    @Scheduled(fixedDelayString = "${meetmate.otp.purge-delay-ms:3600000}",
            initialDelayString = "${meetmate.otp.purge-delay-ms:3600000}")
    public void purgeExpired() {
        int deleted = challenges.deleteExpiredBefore(clock.instant().minus(RETENTION));
        if (deleted > 0) {
            log.info("Deleted {} expired OTP challenges", deleted);
        }
    }

    private void checkSendLimits(OtpPurpose purpose, String email, Instant now) {
        List<Instant> sent = challenges.sentSince(purpose.name(), email, now.minus(SEND_WINDOW));
        if (sent.isEmpty()) {
            return;
        }
        long resendWait = secondsUntil(sent.getLast().plus(RESEND_AFTER), now);
        if (resendWait > 0) {
            throw rateLimited(resendWait);
        }
        if (sent.size() >= MAX_SENDS_PER_HOUR) {
            // Được gửi tiếp khi lần gửi này rời cửa sổ 1 giờ.
            Instant leaves = sent.get(sent.size() - MAX_SENDS_PER_HOUR).plus(SEND_WINDOW);
            throw rateLimited(Math.max(1, secondsUntil(leaves, now)));
        }
    }

    private BusinessException wrongOtp(Challenge challenge) {
        challenges.recordFailure(challenge.id(), MAX_ATTEMPTS);
        int remaining = MAX_ATTEMPTS - challenges.latest(challenge.purpose(), challenge.email())
                .filter(latest -> latest.id().equals(challenge.id()))
                .map(Challenge::failedAttempts).orElse(MAX_ATTEMPTS);
        if (remaining <= 0) {
            return attemptsExceeded();
        }
        return new BusinessException(ErrorCode.OTP_INVALID, "Wrong OTP", Map.of("remainingAttempts", remaining));
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static long secondsUntil(Instant at, Instant now) {
        long millis = Duration.between(now, at).toMillis();
        return millis <= 0 ? 0 : (millis + 999) / 1000;
    }

    private static BusinessException rateLimited(long retryAfterSeconds) {
        return new BusinessException(ErrorCode.OTP_RATE_LIMITED, "Too many OTP requests",
                Map.of("retryAfterSeconds", retryAfterSeconds));
    }

    private static BusinessException expired() {
        return new BusinessException(ErrorCode.OTP_EXPIRED, "OTP expired, request a new one");
    }

    private static BusinessException attemptsExceeded() {
        return new BusinessException(ErrorCode.OTP_ATTEMPTS_EXCEEDED, "Too many wrong OTP attempts, request a new one");
    }

    private static BusinessException verificationExpired() {
        return new BusinessException(ErrorCode.VERIFICATION_EXPIRED, "Verification expired, start again");
    }

    /** OTP gốc chỉ dùng để gửi email, không lưu, không log. */
    public record Issued(UUID id, String otp) {
        @Override
        public String toString() {
            return "Issued[id=" + id + "]";
        }
    }
}
