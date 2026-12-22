package vn.meetmate.meeting.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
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
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.common.ServiceCaller;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.response.AgendaItemResponse;
import vn.meetmate.meeting.dto.response.FocusPolicyResponse;
import vn.meetmate.meeting.dto.response.InternalMeetingResponse;
import vn.meetmate.meeting.dto.response.InternalParticipantResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.dto.response.ViewableMeetingsResponse;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.InternalMeetingService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** NEN-MEET-02: schema, x-allowed-callers và lỗi của ba endpoint nội bộ. */
@WebMvcTest(InternalMeetingController.class)
@Import({SecurityConfig.class, InternalMeetingControllerTest.Config.class})
class InternalMeetingControllerTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Instant STARTED = Instant.parse("2026-12-15T02:00:00Z");

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private InternalMeetingService internalService;

    @Test
    void aiAndTaskServiceReadMeetingWithSnapshotValues() throws Exception {
        when(internalService.getMeeting(MEETING)).thenReturn(meeting());

        for (RequestPostProcessor caller : List.of(service("meetmate-ai-service", "SVC_AI"),
                service("meetmate-task-service", "SVC_TASK"))) {
            mvc.perform(get("/internal/meetings/{id}", MEETING).with(caller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                    .andExpect(jsonPath("$.status").value("ENDED"))
                    .andExpect(jsonPath("$.captureMode").value("PER_DEVICE"))
                    .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"))
                    .andExpect(jsonPath("$.startedAt").value("2026-12-15T02:00:00Z"))
                    .andExpect(jsonPath("$.transcriptRetentionDays").value(90))
                    .andExpect(jsonPath("$.focusPolicy.level").value("MEDIUM"))
                    .andExpect(jsonPath("$.agenda[0].title").value("Demo"))
                    .andExpect(jsonPath("$.participants[1].status").value("REMOVED"));
        }
    }

    @Test
    void callerOutsideAllowedListGets403() throws Exception {
        mvc.perform(get("/internal/meetings/{id}", MEETING).with(service("meetmate-focus-service", "SVC_FOCUS")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/meetings/viewable").param("teamId", TEAM.toString())
                        .param("userId", LAN.toString()).with(service("meetmate-task-service", "SVC_TASK")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/meetings/{id}/participants/{userId}", MEETING, LAN)
                        .with(service("meetmate-task-service", "SVC_TASK")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(internalService);
    }

    @Test
    void userTokenCannotCallInternalApi() throws Exception {
        UsernamePasswordAuthenticationToken user = UsernamePasswordAuthenticationToken.authenticated(
                new Actor(LAN, BusinessRole.USER, null), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mvc.perform(get("/internal/meetings/{id}", MEETING).with(authentication(user)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/meetings/{id}", MEETING))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(internalService);
    }

    @Test
    void missingMeetingIs404() throws Exception {
        when(internalService.getMeeting(MEETING)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));

        mvc.perform(get("/internal/meetings/{id}", MEETING).with(service("meetmate-ai-service", "SVC_AI")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void focusAndNotificationReadParticipantRights() throws Exception {
        when(internalService.getParticipant(MEETING, LAN)).thenReturn(new InternalParticipantResponse(MEETING, TEAM,
                LAN, "Lan", ParticipantRole.HOST, ParticipantStatus.JOINED, MeetingStatus.LIVE, true, true));

        for (RequestPostProcessor caller : List.of(service("meetmate-ai-service", "SVC_AI"),
                service("meetmate-focus-service", "SVC_FOCUS"),
                service("meetmate-notification-service", "SVC_NOTIFICATION"))) {
            mvc.perform(get("/internal/meetings/{id}/participants/{userId}", MEETING, LAN).with(caller))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.teamId").value(TEAM.toString()))
                    .andExpect(jsonPath("$.displayName").value("Lan"))
                    .andExpect(jsonPath("$.role").value("HOST"))
                    .andExpect(jsonPath("$.status").value("JOINED"))
                    .andExpect(jsonPath("$.meetingStatus").value("LIVE"))
                    .andExpect(jsonPath("$.consentValid").value(true))
                    .andExpect(jsonPath("$.sendsAudio").value(true));
        }
    }

    @Test
    void notInvitedIsNotAParticipant() throws Exception {
        when(internalService.getParticipant(MEETING, HA))
                .thenThrow(new BusinessException(ErrorCode.NOT_A_PARTICIPANT, "User is not invited"));

        mvc.perform(get("/internal/meetings/{id}/participants/{userId}", MEETING, HA)
                        .with(service("meetmate-focus-service", "SVC_FOCUS")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_A_PARTICIPANT"));
    }

    @Test
    void viewableReturnsMeetingIds() throws Exception {
        when(internalService.viewableMeetings(TEAM, LAN)).thenReturn(new ViewableMeetingsResponse(List.of(MEETING)));

        mvc.perform(get("/internal/meetings/viewable").param("teamId", TEAM.toString())
                        .param("userId", LAN.toString()).with(service("meetmate-ai-service", "SVC_AI")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingIds[0]").value(MEETING.toString()));
    }

    @Test
    void viewableWithoutUserIdIs400() throws Exception {
        mvc.perform(get("/internal/meetings/viewable").param("teamId", TEAM.toString())
                        .with(service("meetmate-ai-service", "SVC_AI")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(internalService);
    }

    private static RequestPostProcessor service(String clientId, String role) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(new ServiceCaller(clientId), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static InternalMeetingResponse meeting() {
        return new InternalMeetingResponse(MEETING, TEAM, "Họp sprint 3", MeetingStatus.ENDED, CaptureMode.PER_DEVICE,
                LlmMode.EXTERNAL_API, LAN, "Asia/Ho_Chi_Minh", STARTED, STARTED.plusSeconds(3600), 90,
                new FocusPolicyResponse(true, FocusLevel.MEDIUM, false, List.of("figma")),
                List.of(new AgendaItemResponse(1, "Demo")),
                List.of(new ParticipantResponse(LAN, "Lan", null, ParticipantRole.HOST, ParticipantStatus.LEFT,
                                STARTED, true, false, false),
                        new ParticipantResponse(HA, "Hà", null, ParticipantRole.PARTICIPANT,
                                ParticipantStatus.REMOVED, null, true, false, false)));
    }
}
