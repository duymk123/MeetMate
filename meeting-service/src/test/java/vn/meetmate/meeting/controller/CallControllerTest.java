package vn.meetmate.meeting.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.response.CallTokenResponse;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.CallService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CallController.class)
@Import({SecurityConfig.class, CallControllerTest.Config.class})
class CallControllerTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final Actor ACTOR = new Actor(UUID.fromString("22222222-2222-4222-8222-222222222222"),
            BusinessRole.USER, null);
    private static final String PATH = "/api/v1/meetings/{id}/call-token";

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CallService callService;

    @Test
    void returnsTicketAndForbidsCaching() throws Exception {
        when(callService.issueToken(ACTOR, MEETING)).thenReturn(new CallTokenResponse("wss://test.livekit.cloud",
                "jwt", Instant.parse("2026-12-23T03:10:00Z")));
        mvc.perform(post(PATH, MEETING).with(authentication(new UsernamePasswordAuthenticationToken(ACTOR, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.url").value("wss://test.livekit.cloud"))
                .andExpect(jsonPath("$.token").value("jwt"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-23T03:10:00Z"));
    }

    @Test
    void missingKeysGive503() throws Exception {
        when(callService.issueToken(ACTOR, MEETING))
                .thenThrow(new BusinessException(ErrorCode.CALL_SERVICE_UNAVAILABLE, "Video calling is not configured"));
        mvc.perform(post(PATH, MEETING).with(authentication(new UsernamePasswordAuthenticationToken(ACTOR, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CALL_SERVICE_UNAVAILABLE"));
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(post(PATH, MEETING)).andExpect(status().isUnauthorized());
        verifyNoInteractions(callService);
    }
}
