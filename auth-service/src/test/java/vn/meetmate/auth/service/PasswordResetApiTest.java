package vn.meetmate.auth.service;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.OutboxPublisher;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-AUTH-04 Quên và đặt lại mật khẩu: /auth/password/forgot, /verify, /reset. Keycloak và SMTP được mock. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authreset;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PasswordResetApiTest {
    private static final Pattern OTP = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean OutboxPublisher publisher;
    @MockitoBean JavaMailSender mail;
    private String email;
    private UUID userId;

    @BeforeAll
    void schema() throws Exception {
        AuthTestSchema.create(db);
    }

    @BeforeEach
    void account() {
        reset(keycloak, mail);
        email = "ha-" + UUID.randomUUID() + "@meetmate.local";
        userId = AuthTestSchema.insertProfile(db, email, "Lê Thu Hà", "Hà");
    }

    @Test
    void activeAccountReceivesTheCodeByEmail() throws Exception {
        forgot(email.toUpperCase()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.resendAfterSeconds").value(60));

        SimpleMailMessage message = mailSent();
        assertThat(message.getTo()).containsExactly(email);
        assertThat(message.getSubject()).isEqualTo("Mã đặt lại mật khẩu MeetMate");
        assertThat(db.queryForObject("SELECT purpose FROM otp_challenges WHERE email = ?", String.class, email))
                .isEqualTo("PASSWORD_RESET");
    }

    @Test
    void unknownAndDisabledEmailsGetTheSameAnswerButNoEmail() throws Exception {
        String unknown = "khong-co-" + UUID.randomUUID() + "@meetmate.local";
        AuthTestSchema.disable(db, userId);

        forgot(unknown).andExpect(status().isAccepted()).andExpect(jsonPath("$.expiresInSeconds").value(300));
        forgot(email).andExpect(status().isAccepted()).andExpect(jsonPath("$.resendAfterSeconds").value(60));
        verify(mail, after(300).never()).send(any(SimpleMailMessage.class));

        // BR-AUTH-05: bước kiểm OTP cũng trả như email có tài khoản.
        verifyOtp(unknown, "123456").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.remainingAttempts").value(4));
        forgot(unknown).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_RATE_LIMITED"));
    }

    @Test
    void resetSetsThePasswordEndsEverySessionAndUsesTheTokenOnce() throws Exception {
        String token = resetToken();

        resetPassword(token, "Matkhaumoi1").andExpect(status().isNoContent());

        verify(keycloak).resetPassword(userId, "Matkhaumoi1");
        verify(keycloak).logoutAllSessions(userId);
        verify(keycloak).clearLoginFailures(userId);
        assertThat(latestStatus()).isEqualTo("CONSUMED");
        resetPassword(token, "Matkhaumoi1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
    }

    @Test
    void weakNewPasswordIsRejectedBeforeKeycloak() throws Exception {
        String token = resetToken();

        for (String weak : new String[]{"matkhaumoi", "12345678", email}) {
            resetPassword(token, weak).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        }
        verify(keycloak, never()).resetPassword(any(), anyString());
        assertThat(latestStatus()).isEqualTo("VERIFIED");
    }

    @Test
    void expiredOrForeignTokensAreRejected() throws Exception {
        String token = resetToken();
        db.update("UPDATE otp_challenges SET token_expires_at = ? WHERE email = ?",
                LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1), email);
        resetPassword(token, "Matkhaumoi1").andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));

        // Token của bước đăng ký không đặt lại được mật khẩu.
        String registerToken = "token-dang-ky-" + UUID.randomUUID();
        db.update("""
                INSERT INTO otp_challenges (id, purpose, email, otp_hash, status, failed_attempts, expires_at, verified_at,
                    token_hash, token_expires_at, created_at)
                VALUES (?, 'REGISTER', ?, ?, 'VERIFIED', 0, ?, ?, ?, ?, ?)
                """, UUID.randomUUID().toString(), email, "0".repeat(64), LocalDateTime.now(ZoneOffset.UTC).plusMinutes(5),
                LocalDateTime.now(ZoneOffset.UTC), Hashes.sha256Hex(registerToken),
                LocalDateTime.now(ZoneOffset.UTC).plusMinutes(15), LocalDateTime.now(ZoneOffset.UTC));
        resetPassword(registerToken, "Matkhaumoi1").andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
        verify(keycloak, never()).resetPassword(any(), anyString());
    }

    @Test
    void keycloakOutageKeepsTheTokenForARetry() throws Exception {
        String token = resetToken();
        doThrow(new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "down"))
                .when(keycloak).logoutAllSessions(userId);

        resetPassword(token, "Matkhaumoi1").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));
        assertThat(latestStatus()).isEqualTo("VERIFIED");

        doNothing().when(keycloak).logoutAllSessions(userId);
        resetPassword(token, "Matkhaumoi1").andExpect(status().isNoContent());
    }

    private ResultActions forgot(String address) throws Exception {
        return mvc.perform(post("/api/v1/auth/password/forgot").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + address + "\"}"));
    }

    private ResultActions verifyOtp(String address, String otp) throws Exception {
        return mvc.perform(post("/api/v1/auth/password/verify").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + address + "\",\"otp\":\"" + otp + "\"}"));
    }

    private ResultActions resetPassword(String token, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/password/reset").contentType(APPLICATION_JSON)
                .content("{\"resetToken\":\"" + token + "\",\"newPassword\":\"" + password + "\"}"));
    }

    private String resetToken() throws Exception {
        forgot(email).andExpect(status().isAccepted());
        Matcher matcher = OTP.matcher(mailSent().getText());
        assertThat(matcher.find()).isTrue();
        String body = verifyOtp(email, matcher.group(1)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.resetToken");
    }

    /** Email gửi sau khi trả response. */
    private SimpleMailMessage mailSent() {
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, timeout(2_000)).send(sent.capture());
        return sent.getValue();
    }

    private String latestStatus() {
        return db.queryForObject("""
                SELECT status FROM otp_challenges WHERE email = ? AND purpose = 'PASSWORD_RESET'
                ORDER BY created_at DESC LIMIT 1
                """, String.class, email);
    }
}
