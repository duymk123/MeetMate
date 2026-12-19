package vn.meetmate.auth.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.client.OtpMailSender;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.dto.request.OtpVerifyRequest;
import vn.meetmate.auth.dto.request.ResetPasswordRequest;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.dto.response.ResetTokenResponse;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.repository.OtpChallengeQueries.Challenge;
import vn.meetmate.auth.repository.UserProfileQueries;
import vn.meetmate.auth.repository.UserProfileQueries.Profile;
import vn.meetmate.auth.service.Emails;
import vn.meetmate.auth.service.OtpChallenges;
import vn.meetmate.auth.service.OtpChallenges.Issued;
import vn.meetmate.auth.service.OtpPurpose;
import vn.meetmate.auth.service.Passwords;
import vn.meetmate.auth.service.PasswordResetService;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class PasswordResetServiceImpl implements PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetServiceImpl.class);

    private final OtpChallenges otps;
    private final OtpMailSender mailer;
    private final KeycloakClient keycloak;
    private final UserProfileQueries profiles;
    private final TaskExecutor mailExecutor;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PasswordResetServiceImpl(OtpChallenges otps, OtpMailSender mailer, KeycloakClient keycloak,
                                    UserProfileQueries profiles,
                                    @Qualifier("applicationTaskExecutor") TaskExecutor mailExecutor,
                                    PlatformTransactionManager manager, Clock clock) {
        this.otps = otps;
        this.mailer = mailer;
        this.keycloak = keycloak;
        this.profiles = profiles;
        this.mailExecutor = mailExecutor;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
    }

    /**
     * UC-AUTH-04 bước 2, BR-AUTH-05. Email nào cũng tạo challenge và áp cùng giới hạn gửi, nên response và bước kiểm
     * OTP giống nhau dù email có tài khoản hay không. Chỉ tài khoản đang hoạt động mới được gửi email (E4); email gửi
     * sau khi trả response để thời gian phản hồi cũng không lộ điều đó. Gửi lỗi thì bỏ challenge, khách gửi lại mã.
     */
    @Override
    public OtpSentResponse requestOtp(String rawEmail) {
        String email = Emails.normalize(rawEmail);
        Issued issued = otps.issue(OtpPurpose.PASSWORD_RESET, email);
        boolean active = profiles.findByEmail(email).filter(profile -> !profile.disabled()).isPresent();
        if (active) {
            try {
                mailExecutor.execute(() -> deliver(email, issued));
            } catch (TaskRejectedException busy) {
                log.warn("Password reset email was not queued: executor is full");
                otps.discard(issued.id());
            }
        }
        return OtpChallenges.SENT;
    }

    private void deliver(String email, Issued issued) {
        try {
            mailer.send(email, issued.otp(), OtpPurpose.PASSWORD_RESET);
        } catch (BusinessException deliveryFailed) {
            // Đã ghi log trong OtpMailSender. Lần gửi này không tính vào giới hạn.
            otps.discard(issued.id());
        }
    }

    /** UC-AUTH-04 bước 4. */
    @Override
    public ResetTokenResponse verifyOtp(OtpVerifyRequest request) {
        String token = otps.verify(OtpPurpose.PASSWORD_RESET, Emails.normalize(request.email()), request.otp());
        return new ResetTokenResponse(token, OtpChallenges.TOKEN_TTL.toSeconds());
    }

    /**
     * UC-AUTH-04 bước 6. Đặt mật khẩu qua Keycloak admin API, thu hồi mọi phiên, gỡ khóa tạm do đăng nhập sai (V03)
     * vì chủ email vừa chứng minh quyền với tài khoản, rồi mới đánh dấu token đã dùng. Keycloak lỗi giữa chừng thì
     * token vẫn dùng lại được; các bước trên làm lại không sao.
     */
    @Override
    public void reset(ResetPasswordRequest request) {
        Challenge challenge = otps.redeem(OtpPurpose.PASSWORD_RESET, request.resetToken());
        String email = challenge.email();
        Optional<Profile> profile = profiles.findByEmail(email);
        if (profile.isEmpty() || profile.get().disabled()) {
            // Email không có tài khoản hoặc tài khoản vừa bị khóa: không có gì để đặt lại.
            throw new BusinessException(ErrorCode.VERIFICATION_EXPIRED, "Verification expired, start again");
        }
        if (!Passwords.acceptable(request.newPassword(), email)) {
            throw new BusinessException(ErrorCode.WEAK_PASSWORD, "Password does not meet the policy");
        }
        UUID userId = profile.get().id();
        keycloak.resetPassword(userId, request.newPassword());
        keycloak.logoutAllSessions(userId);
        keycloak.clearLoginFailures(userId);
        tx.executeWithoutResult(status -> otps.consume(challenge, clock.instant()));
    }
}
