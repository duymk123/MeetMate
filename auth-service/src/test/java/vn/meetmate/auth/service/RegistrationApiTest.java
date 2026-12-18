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
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.client.KeycloakClient.TokenSet;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.entity.OutboxEvent;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.OutboxPublisher;
import vn.meetmate.auth.repository.OutboxEventRepository;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-AUTH-01 Đăng ký: /auth/register/otp, /verify, /register. Keycloak và SMTP được mock. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authregister;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RegistrationApiTest {
    private static final TokenSet TOKENS = new TokenSet("access-1", 300, "refresh-1", 604800);
    private static final Pattern OTP = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired OutboxEventRepository outbox;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean OutboxPublisher publisher;
    @MockitoBean JavaMailSender mail;
    private String email;

    @BeforeAll
    void schema() throws Exception {
        AuthTestSchema.create(db);
    }

    @BeforeEach
    void freshEmail() {
        reset(keycloak, mail);
        email = "khach-" + UUID.randomUUID() + "@meetmate.local";
    }

    @Test
    void otpIsEmailedAndOnlyItsHashIsStored() throws Exception {
        requestOtp(email.toUpperCase()).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.resendAfterSeconds").value(60));

        SimpleMailMessage message = lastMail();
        assertThat(message.getTo()).containsExactly(email);
        String otp = otpIn(message);
        Map<String, Object> row = db.queryForMap("SELECT id, otp_hash, status, failed_attempts FROM otp_challenges WHERE email = ?", email);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("failed_attempts")).isEqualTo(0);
        assertThat(row.get("otp_hash")).isEqualTo(Hashes.sha256Hex(otp + row.get("id")));
    }

    @Test
    void registeredEmailGetsNoOtp() throws Exception {
        AuthTestSchema.insertProfile(db, email, "Nguyễn Thị Lan", "Lan");

        requestOtp(email).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
        verify(mail, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void resendWithinSixtySecondsIsRateLimited() throws Exception {
        requestOtp(email).andExpect(status().isAccepted());

        requestOtp(email).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("OTP_RATE_LIMITED"))
                .andExpect(jsonPath("$.retryAfterSeconds", allOf(greaterThan(0), lessThanOrEqualTo(60))));
    }

    @Test
    void sixthSendWithinAnHourWaitsUntilTheOldestLeavesTheWindow() throws Exception {
        for (int minutesAgo = 50; minutesAgo >= 10; minutesAgo -= 10) {
            insertSent(email, minutesAgo);
        }

        requestOtp(email).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("OTP_RATE_LIMITED"))
                .andExpect(jsonPath("$.retryAfterSeconds", allOf(greaterThan(590), lessThanOrEqualTo(600))));
    }

    @Test
    void failedEmailDoesNotCountAgainstTheLimit() throws Exception {
        doThrow(new MailSendException("SMTP down")).when(mail).send(any(SimpleMailMessage.class));

        requestOtp(email).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("EMAIL_DELIVERY_FAILED"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM otp_challenges WHERE email = ?", Integer.class, email)).isZero();

        reset(mail);
        requestOtp(email).andExpect(status().isAccepted());
    }

    @Test
    void wrongOtpCountsDownThenLocksTheChallenge() throws Exception {
        String otp = sendOtp(email);
        String wrong = "%06d".formatted((Integer.parseInt(otp) + 1) % 1_000_000);

        for (int remaining = 4; remaining >= 1; remaining--) {
            verifyOtp(email, wrong).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("OTP_INVALID"))
                    .andExpect(jsonPath("$.remainingAttempts").value(remaining));
        }
        verifyOtp(email, wrong).andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
        verifyOtp(email, otp).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
        assertThat(latestStatus(email)).isEqualTo("LOCKED");
    }

    @Test
    void expiredOtpIsRejected() throws Exception {
        String otp = sendOtp(email);
        db.update("UPDATE otp_challenges SET expires_at = ? WHERE email = ?", minutesAgo(1), email);

        verifyOtp(email, otp).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
        assertThat(latestStatus(email)).isEqualTo("EXPIRED");
    }

    @Test
    void resendReplacesThePreviousCode() throws Exception {
        String first = sendOtp(email);
        db.update("UPDATE otp_challenges SET created_at = ? WHERE email = ?", minutesAgo(2), email);
        String second = sendOtp(email);

        if (!first.equals(second)) {
            verifyOtp(email, first).andExpect(jsonPath("$.code").value("OTP_INVALID"));
        }
        verifyOtp(email, second).andExpect(status().isOk());
        assertThat(db.queryForList("SELECT status FROM otp_challenges WHERE email = ? ORDER BY created_at", String.class, email))
                .containsExactly("SUPERSEDED", "VERIFIED");
    }

    @Test
    void registerCreatesTheAccountRecordsTheEventAndLogsIn() throws Exception {
        String token = verifiedToken(email);
        UUID userId = UUID.randomUUID();
        when(keycloak.createUser(email, "Nguyễn Thị Lan", "Matkhau123")).thenReturn(userId);
        when(keycloak.passwordGrant(email, "Matkhau123")).thenReturn(TOKENS);

        register(token, "  Nguyễn Thị Lan ", "Lan", "Matkhau123").andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accessToken").value("access-1"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-1"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"));

        verify(keycloak).assignRealmRole(userId, "USER");
        Map<String, Object> profile = db.queryForMap("SELECT * FROM user_profiles WHERE id = ?", userId.toString());
        assertThat(profile).containsEntry("EMAIL", email).containsEntry("FULL_NAME", "Nguyễn Thị Lan")
                .containsEntry("DISPLAY_NAME", "Lan").containsEntry("STATUS", "ACTIVE");
        assertThat(latestStatus(email)).isEqualTo("CONSUMED");
        List<OutboxEvent> events = outbox.findAll().stream().filter(event -> userId.equals(event.getAggregateId())).toList();
        assertThat(events).singleElement().satisfies(event -> assertThat(event.getEventType()).isEqualTo("user.registered"));
        String payload = events.getFirst().getPayload();
        assertThat(JsonPath.<String>read(payload, "$.messageId")).isEqualTo(events.getFirst().getId().toString());
        assertThat(JsonPath.<String>read(payload, "$.userId")).isEqualTo(userId.toString());
        assertThat(JsonPath.<String>read(payload, "$.email")).isEqualTo(email);
        assertThat(JsonPath.<String>read(payload, "$.fullName")).isEqualTo("Nguyễn Thị Lan");
        assertThat(JsonPath.<String>read(payload, "$.displayName")).isEqualTo("Lan");
        assertThat(JsonPath.<String>read(payload, "$.registeredAt")).isNotBlank();

        register(token, "Nguyễn Thị Lan", "Lan", "Matkhau123").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
    }

    @Test
    void emptyDisplayNameTakesTheFullNameCutToFiftyCharacters() throws Exception {
        String token = verifiedToken(email);
        String fullName = "Tôn Nữ " + "Phương".repeat(12);
        UUID userId = UUID.randomUUID();
        when(keycloak.createUser(anyString(), anyString(), anyString())).thenReturn(userId);
        when(keycloak.passwordGrant(email, "Matkhau123")).thenReturn(TOKENS);

        register(token, fullName, "   ", "Matkhau123").andExpect(status().isCreated());

        assertThat(db.queryForObject("SELECT display_name FROM user_profiles WHERE id = ?", String.class, userId.toString()))
                .isEqualTo(fullName.substring(0, 50));
    }

    @Test
    void expiredVerificationTokenIsRejectedBeforeKeycloak() throws Exception {
        String token = verifiedToken(email);
        db.update("UPDATE otp_challenges SET token_expires_at = ? WHERE email = ?", minutesAgo(1), email);

        register(token, "Nguyễn Thị Lan", null, "Matkhau123").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
        register("khong-phai-token", "Nguyễn Thị Lan", null, "Matkhau123")
                .andExpect(jsonPath("$.code").value("VERIFICATION_EXPIRED"));
        verify(keycloak, never()).createUser(anyString(), anyString(), anyString());
    }

    @Test
    void weakPasswordsAreRejectedBeforeKeycloak() throws Exception {
        String token = verifiedToken(email);

        for (String weak : new String[]{"matkhaudai", "12345678", "Ab1", email.toUpperCase()}) {
            register(token, "Nguyễn Thị Lan", null, weak).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        }
        verify(keycloak, never()).createUser(anyString(), anyString(), anyString());
        assertThat(latestStatus(email)).isEqualTo("VERIFIED");
    }

    @Test
    void keycloakOutageCreatesNoProfileAndKeepsTheToken() throws Exception {
        String token = verifiedToken(email);
        when(keycloak.createUser(anyString(), anyString(), anyString()))
                .thenThrow(new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "down"));

        register(token, "Nguyễn Thị Lan", null, "Matkhau123").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));

        assertThat(db.queryForObject("SELECT COUNT(*) FROM user_profiles WHERE email = ?", Integer.class, email)).isZero();
        assertThat(latestStatus(email)).isEqualTo("VERIFIED");
    }

    @Test
    void failedRoleAssignmentDeletesTheNewKeycloakUser() throws Exception {
        String token = verifiedToken(email);
        UUID userId = UUID.randomUUID();
        when(keycloak.createUser(anyString(), anyString(), anyString())).thenReturn(userId);
        doThrow(new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "down"))
                .when(keycloak).assignRealmRole(userId, "USER");

        register(token, "Nguyễn Thị Lan", null, "Matkhau123").andExpect(status().isServiceUnavailable());

        verify(keycloak).deleteUserQuietly(userId);
        verify(keycloak, never()).passwordGrant(anyString(), anyString());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM user_profiles WHERE email = ?", Integer.class, email)).isZero();
        assertThat(latestStatus(email)).isEqualTo("VERIFIED");
    }

    @Test
    void invalidInputIsAValidationError() throws Exception {
        requestOtp("khong-phai-email").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyOtp(email, "12ab56").andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        register("token", " A ", null, "Matkhau123").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("fullName"));
    }

    private ResultActions requestOtp(String address) throws Exception {
        return mvc.perform(post("/api/v1/auth/register/otp").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + address + "\"}"));
    }

    private ResultActions verifyOtp(String address, String otp) throws Exception {
        return mvc.perform(post("/api/v1/auth/register/verify").contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + address + "\",\"otp\":\"" + otp + "\"}"));
    }

    private ResultActions register(String token, String fullName, String displayName, String password) throws Exception {
        String display = displayName == null ? "" : ",\"displayName\":\"" + displayName + "\"";
        return mvc.perform(post("/api/v1/auth/register").contentType(APPLICATION_JSON)
                .content("{\"verificationToken\":\"" + token + "\",\"fullName\":\"" + fullName + "\"" + display
                        + ",\"password\":\"" + password + "\"}"));
    }

    private String sendOtp(String address) throws Exception {
        reset(mail);
        requestOtp(address).andExpect(status().isAccepted());
        return otpIn(lastMail());
    }

    private String verifiedToken(String address) throws Exception {
        String body = verifyOtp(address, sendOtp(address)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.verificationToken");
    }

    private SimpleMailMessage lastMail() {
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        return sent.getValue();
    }

    private static String otpIn(SimpleMailMessage message) {
        Matcher matcher = OTP.matcher(message.getText());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private String latestStatus(String address) {
        return db.queryForObject("SELECT status FROM otp_challenges WHERE email = ? ORDER BY created_at DESC LIMIT 1",
                String.class, address);
    }

    /** Lần gửi cũ, đã bị thay bằng mã mới. */
    private void insertSent(String address, int minutesAgo) {
        db.update("""
                INSERT INTO otp_challenges (id, purpose, email, otp_hash, status, failed_attempts, expires_at, created_at)
                VALUES (?, 'REGISTER', ?, ?, 'SUPERSEDED', 0, ?, ?)
                """, UUID.randomUUID().toString(), address, "0".repeat(64), minutesAgo(minutesAgo - 5),
                minutesAgo(minutesAgo));
    }

    private static LocalDateTime minutesAgo(int minutes) {
        return LocalDateTime.now(ZoneOffset.UTC).minusMinutes(minutes);
    }
}
