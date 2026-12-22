package vn.meetmate.meeting.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.common.TermsSection;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.request.HeartbeatRequest;
import vn.meetmate.meeting.dto.response.ConsentResponse;
import vn.meetmate.meeting.dto.response.FocusPolicyResponse;
import vn.meetmate.meeting.dto.response.MeetingTermsResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.ParticipationService;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ParticipantController.class)
@Import({SecurityConfig.class, ParticipantControllerTest.Config.class})
class ParticipantControllerTest {
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final Actor ACTOR = new Actor(MINH, BusinessRole.USER, "minh@meetmate.local");
    private static final Instant AT = Instant.parse("2026-12-15T01:50:00Z");

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ParticipationService participationService;

    @Test
    void termsReturnSectionsInOrderAndMyConsent() throws Exception {
        when(participationService.getTerms(ACTOR, MEETING)).thenReturn(new MeetingTermsResponse(MEETING, 2,
                CaptureMode.PER_DEVICE, LlmMode.EXTERNAL_API,
                new FocusPolicyResponse(true, FocusLevel.MEDIUM, false, List.of()),
                List.of(new TermsSection(TermsSection.Key.RECORDING, "Ghi âm", "..."),
                        new TermsSection(TermsSection.Key.TRANSCRIPTION, "Phiên âm và lưu trữ", "...")),
                new ConsentResponse(MEETING, MINH, 2, AT)));

        mvc.perform(get("/api/v1/meetings/{id}/terms", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.termsVersion").value(2))
                .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"))
                .andExpect(jsonPath("$.sections[0].key").value("RECORDING"))
                .andExpect(jsonPath("$.sections[1].title").value("Phiên âm và lưu trữ"))
                .andExpect(jsonPath("$.myConsent.consentedAt").value("2026-12-15T01:50:00Z"));
    }

    @Test
    void consentReturns200() throws Exception {
        when(participationService.consent(ACTOR, MEETING, 2)).thenReturn(new ConsentResponse(MEETING, MINH, 2, AT));

        mvc.perform(post("/api/v1/meetings/{id}/consent", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"termsVersion\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(MINH.toString()))
                .andExpect(jsonPath("$.termsVersion").value(2));
    }

    @Test
    void consentWithoutValidVersionIs400() throws Exception {
        mvc.perform(post("/api/v1/meetings/{id}/consent", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("termsVersion"));
        mvc.perform(post("/api/v1/meetings/{id}/consent", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"termsVersion\":0}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(participationService);
    }

    @Test
    void outdatedTermsIs409() throws Exception {
        when(participationService.consent(ACTOR, MEETING, 1))
                .thenThrow(new BusinessException(ErrorCode.TERMS_OUTDATED, "Terms changed"));

        mvc.perform(post("/api/v1/meetings/{id}/consent", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"termsVersion\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TERMS_OUTDATED"));
    }

    @Test
    void notOpenYetCarriesOpensAt() throws Exception {
        when(participationService.join(ACTOR, MEETING)).thenThrow(new BusinessException(
                ErrorCode.MEETING_NOT_OPEN_YET, "Meeting is not open yet",
                Map.of("opensAt", Instant.parse("2026-12-15T01:30:00Z"))));

        mvc.perform(post("/api/v1/meetings/{id}/join", MEETING).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEETING_NOT_OPEN_YET"))
                .andExpect(jsonPath("$.opensAt").value("2026-12-15T01:30:00Z"));
    }

    @Test
    void consentRequiredIs409() throws Exception {
        when(participationService.join(ACTOR, MEETING))
                .thenThrow(new BusinessException(ErrorCode.CONSENT_REQUIRED, "Consent required"));

        mvc.perform(post("/api/v1/meetings/{id}/join", MEETING).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
    }

    @Test
    void heartbeatAndLeaveReturn204() throws Exception {
        mvc.perform(post("/api/v1/meetings/{id}/heartbeat", MEETING).with(user()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mvc.perform(post("/api/v1/meetings/{id}/leave", MEETING).with(user()))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/meetings/{id}/heartbeat", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"micOn\":true,\"cameraOn\":false}"))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/meetings/{id}/heartbeat", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"micOn\":true}"))
                .andExpect(status().isBadRequest());
        verify(participationService).heartbeat(ACTOR, MEETING, null);
        verify(participationService).heartbeat(ACTOR, MEETING, new HeartbeatRequest(true, false));
        verify(participationService).leave(ACTOR, MEETING);
    }

    @Test
    void heartbeatWhenNotJoinedIs409() throws Exception {
        doThrow(new BusinessException(ErrorCode.INVALID_STATE, "Participant is not in the meeting room"))
                .when(participationService).heartbeat(ACTOR, MEETING, null);

        mvc.perform(post("/api/v1/meetings/{id}/heartbeat", MEETING).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void participantsHaveNoConsentField() throws Exception {
        when(participationService.listParticipants(ACTOR, MEETING)).thenReturn(List.of(
                new ParticipantResponse(MINH, "Minh", null, ParticipantRole.PARTICIPANT, ParticipantStatus.JOINED,
                        AT, true, false, true)));

        mvc.perform(get("/api/v1/meetings/{id}/participants", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("JOINED"))
                .andExpect(jsonPath("$[0].micOn").value(false))
                .andExpect(jsonPath("$[0].cameraOn").value(true))
                .andExpect(jsonPath("$[0].joinedAt").value("2026-12-15T01:50:00Z"))
                .andExpect(jsonPath("$[0].consentRequired").doesNotExist());
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(post("/api/v1/meetings/{id}/join", MEETING))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(participationService);
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
