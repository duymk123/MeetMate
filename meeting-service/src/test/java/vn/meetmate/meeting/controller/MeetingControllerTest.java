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
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.MeetingService;
import vn.meetmate.meeting.service.MeetingService.CreateResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MeetingController.class)
@Import({SecurityConfig.class, MeetingControllerTest.Config.class})
class MeetingControllerTest {
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final String KEY = "5f0c7c1e-4b7a-4d55-9a57-0d0b2f0c9e11";
    private static final String BODY = """
            {"teamId":"%s","title":"Họp sprint 3","scheduledStartAt":"2026-12-15T09:00:00+07:00",
             "captureMode":"ROOM","focusPolicy":{"cameraEnabled":true}}""".formatted(TEAM);

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MeetingService meetingService;

    @Test
    void createdMeetingReturns201() throws Exception {
        when(meetingService.create(eq(ACTOR), any(), eq(KEY))).thenReturn(new CreateResult(detail(), true));

        mvc.perform(post("/api/v1/meetings").with(user()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.teamName").value("Nhóm đồ án MeetMate"))
                .andExpect(jsonPath("$.myRole").value("HOST"))
                .andExpect(jsonPath("$.access").value("INVITED"))
                .andExpect(jsonPath("$.minutesStatus").isEmpty())
                .andExpect(jsonPath("$.focusPolicy.appExceptions[0]").value("figma"))
                .andExpect(jsonPath("$.captureModeLive").doesNotExist());
    }

    @Test
    void replayReturns200() throws Exception {
        when(meetingService.create(eq(ACTOR), any(), eq(KEY))).thenReturn(new CreateResult(detail(), false));

        mvc.perform(post("/api/v1/meetings").with(user()).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void inviteeErrorCarriesUserIds() throws Exception {
        UUID stranger = UUID.randomUUID();
        when(meetingService.create(eq(ACTOR), any(), isNull())).thenThrow(new BusinessException(
                ErrorCode.INVITEE_NOT_TEAM_MEMBER, "Some invitees are not team members",
                Map.of("userIds", List.of(stranger))));

        mvc.perform(post("/api/v1/meetings").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVITEE_NOT_TEAM_MEMBER"))
                .andExpect(jsonPath("$.userIds[0]").value(stranger.toString()));
    }

    @Test
    void invalidBodyReturnsFieldErrors() throws Exception {
        String body = """
                {"teamId":"%s","title":"ab","captureMode":"IMPORT","expectedDurationMinutes":10,
                 "agenda":[""],"externalMeetingUrl":"javascript:alert(1)"}""".formatted(TEAM);

        mvc.perform(post("/api/v1/meetings").with(user()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'title')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'captureModeLive')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'expectedDurationMinutes')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'agenda[0]')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field == 'externalMeetingUrl')]").exists());
        verifyNoInteractions(meetingService);
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(post("/api/v1/meetings").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static MeetingDetailResponse detail() {
        Meeting meeting = new Meeting();
        meeting.setId(UUID.randomUUID());
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(LAN);
        meeting.setScheduledStartAt(Instant.parse("2026-12-15T02:00:00Z"));
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setFocusAppExceptions(List.of("figma"));
        meeting.setVersion(0L);
        MeetingParticipant host = new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true);
        meeting.addParticipant(host);
        return MeetingDetailResponse.from(meeting, host, true);
    }
}
