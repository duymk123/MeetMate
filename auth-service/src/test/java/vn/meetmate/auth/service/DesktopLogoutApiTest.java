package vn.meetmate.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.exception.BusinessException;
import vn.meetmate.auth.messaging.OutboxPublisher;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-AUTH-03 Đăng xuất: /auth/desktop/logout. Keycloak được mock; cách đọc lỗi logout kiểm ở KeycloakClientTest. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authlogout;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
class DesktopLogoutApiTest {
    @Autowired MockMvc mvc;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean OutboxPublisher publisher;

    @BeforeEach
    void resetKeycloak() {
        reset(keycloak);
    }

    @Test
    void logoutEndsTheKeycloakSessionWithoutAnAccessToken() throws Exception {
        mvc.perform(post("/api/v1/auth/desktop/logout").contentType(APPLICATION_JSON)
                        .content("{\"refreshToken\":\"refresh-1\"}"))
                .andExpect(status().isNoContent());
        verify(keycloak).logout("refresh-1");
    }

    @Test
    void keycloakOutageIsServiceUnavailable() throws Exception {
        doThrow(new BusinessException(ErrorCode.IDENTITY_PROVIDER_UNAVAILABLE, "Identity provider unavailable"))
                .when(keycloak).logout("refresh-1");

        mvc.perform(post("/api/v1/auth/desktop/logout").contentType(APPLICATION_JSON)
                        .content("{\"refreshToken\":\"refresh-1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("IDENTITY_PROVIDER_UNAVAILABLE"));
    }

    @Test
    void missingTokenIsAValidationError() throws Exception {
        mvc.perform(post("/api/v1/auth/desktop/logout").contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verify(keycloak, never()).logout(anyString());
    }
}
