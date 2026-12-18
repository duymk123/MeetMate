package vn.meetmate.auth.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.auth.client.GrantRejectedException;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.client.OtpMailSender;
import vn.meetmate.auth.common.BusinessRole;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.request.OtpVerifyRequest;
import vn.meetmate.auth.dto.request.RegisterRequest;
import vn.meetmate.auth.dto.response.DesktopTokenResponse;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.dto.response.VerificationTokenResponse;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.KafkaTopics;
import vn.meetmate.auth.messaging.OutboxWriter;
import vn.meetmate.auth.repository.OtpChallengeQueries.Challenge;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.service.Emails;
import vn.meetmate.auth.service.OtpChallenges;
import vn.meetmate.auth.service.OtpChallenges.Issued;
import vn.meetmate.auth.service.OtpPurpose;
import vn.meetmate.auth.service.Passwords;
import vn.meetmate.auth.service.RegistrationService;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class RegistrationServiceImpl implements RegistrationService {
    private static final Logger log = LoggerFactory.getLogger(RegistrationServiceImpl.class);
    private static final int DISPLAY_NAME_MAX = 50;

    private final OtpChallenges otps;
    private final OtpMailSender mailer;
    private final KeycloakClient keycloak;
    private final UserProfileQueries profiles;
    private final OutboxWriter outbox;
    private final TransactionTemplate tx;
    private final Clock clock;

    public RegistrationServiceImpl(OtpChallenges otps, OtpMailSender mailer, KeycloakClient keycloak,
                                   UserProfileQueries profiles, OutboxWriter outbox, PlatformTransactionManager manager,
                                   Clock clock) {
        this.otps = otps;
        this.mailer = mailer;
        this.keycloak = keycloak;
        this.profiles = profiles;
        this.outbox = outbox;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }

    /** UC-AUTH-01 bước 2: email chưa có tài khoản (E1), trong giới hạn gửi (E2), gửi được email (E8). */
    @Override
    public OtpSentResponse requestOtp(String rawEmail) {
        String email = Emails.normalize(rawEmail);
        if (profiles.findByEmail(email).isPresent()) {
            throw emailTaken();
        }
        Issued issued = otps.issue(OtpPurpose.REGISTER, email);
        try {
            mailer.send(email, issued.otp(), OtpPurpose.REGISTER);
        } catch (BusinessException deliveryFailed) {
            otps.discard(issued.id());
            throw deliveryFailed;
        }
        return OtpChallenges.SENT;
    }

    /** UC-AUTH-01 bước 5. */
    @Override
    public VerificationTokenResponse verifyOtp(OtpVerifyRequest request) {
        String token = otps.verify(OtpPurpose.REGISTER, Emails.normalize(request.email()), request.otp());
        return new VerificationTokenResponse(token, OtpChallenges.TOKEN_TTL.toSeconds());
    }

    /**
     * UC-AUTH-01 bước 7, 8. Tạo user Keycloak trước, rồi ghi hồ sơ, đánh dấu token đã dùng và outbox user.registered
     * trong một transaction. Gán role hoặc ghi DB lỗi thì xóa user Keycloak vừa tạo, token vẫn dùng lại được.
     * Đăng nhập thay khách lỗi sau khi đã tạo xong thì trả 503; tài khoản đã có, khách đăng nhập ở SCR-01.
     */
    @Override
    public DesktopTokenResponse register(RegisterRequest request) {
        Challenge challenge = otps.redeem(OtpPurpose.REGISTER, request.verificationToken());
        String email = challenge.email();
        if (!Passwords.acceptable(request.password(), email)) {
            throw new BusinessException(ErrorCode.WEAK_PASSWORD, "Password does not meet the policy");
        }
        if (profiles.findByEmail(email).isPresent()) {
            throw emailTaken();
        }
        String fullName = request.fullName();
        String displayName = request.displayName() != null ? request.displayName() : defaultDisplayName(fullName);

        UUID userId = keycloak.createUser(email, fullName, request.password());
        try {
            keycloak.assignRealmRole(userId, BusinessRole.USER.name());
            Instant now = clock.instant();
            tx.executeWithoutResult(status -> {
                otps.consume(challenge, now);
                profiles.insert(userId, email, fullName, displayName, now);
                Map<String, Object> fields = new LinkedHashMap<>();
                fields.put("userId", userId);
                fields.put("email", email);
                fields.put("fullName", fullName);
                fields.put("displayName", displayName);
                fields.put("registeredAt", now);
                outbox.append(KafkaTopics.USER_REGISTERED, userId, now, fields);
            });
        } catch (RuntimeException failed) {
            keycloak.deleteUserQuietly(userId);
            if (failed instanceof DuplicateKeyException) {
                throw emailTaken();
            }
            throw failed;
        }

        try {
            return DesktopTokenResponse.of(keycloak.passwordGrant(email, request.password()));
        } catch (GrantRejectedException rejected) {
            log.warn("Password grant rejected right after registration");
            throw new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "Identity provider unavailable");
        }
    }

    /** Tên hiển thị để trống thì lấy họ tên, cắt còn 50 ký tự cho vừa display_name. */
    private static String defaultDisplayName(String fullName) {
        if (fullName.codePointCount(0, fullName.length()) <= DISPLAY_NAME_MAX) {
            return fullName;
        }
        return fullName.substring(0, fullName.offsetByCodePoints(0, DISPLAY_NAME_MAX)).strip();
    }

    private static BusinessException emailTaken() {
        return new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED, "Email already registered");
    }
}
