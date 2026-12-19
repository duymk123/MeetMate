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
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.MeetingPause;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.MeetingLifecycleService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MeetingLifecycleController.class)
@Import({SecurityConfig.class, MeetingLifecycleControllerTest.Config.class})
class MeetingLifecycleControllerTest {
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final Instant STARTED = Instant.parse("2026-12-15T02:00:00Z");

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MeetingLifecycleService lifecycleService;

    @Test
    void startReturnsLiveMeetingWithAutoEnd() throws Exception {
        when(lifecycleService.start(ACTOR, MEETING)).thenReturn(detail(MeetingStatus.LIVE, null));

        mvc.perform(post("/api/v1/meetings/{id}/start", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.startedAt").value("2026-12-15T02:00:00Z"))
                .andExpect(jsonPath("$.autoEndAt").value("2026-12-15T06:00:00Z"));
    }

    @Test
    void hostNotJoinedIs409() throws Exception {
        when(lifecycleService.start(ACTOR, MEETING))
                .thenThrow(new BusinessException(ErrorCode.HOST_NOT_JOINED, "Host must join"));

        mvc.perform(post("/api/v1/meetings/{id}/start", MEETING).with(user()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("HOST_NOT_JOINED"));
    }

    @Test
    void pauseReturnsOpenPauseInterval() throws Exception {
        when(lifecycleService.pause(ACTOR, MEETING)).thenReturn(detail(MeetingStatus.PAUSED, 1_320_000L));

        mvc.perform(post("/api/v1/meetings/{id}/pause", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"))
                .andExpect(jsonPath("$.pauses[0].pausedAtMs").value(1_320_000))
                .andExpect(jsonPath("$.pauses[0].resumedAtMs").isEmpty());
    }

    @Test
    void resumeAndEndReturn200() throws Exception {
        when(lifecycleService.resume(ACTOR, MEETING)).thenReturn(detail(MeetingStatus.LIVE, null));
        when(lifecycleService.end(ACTOR, MEETING)).thenReturn(detail(MeetingStatus.ENDED, null));

        mvc.perform(post("/api/v1/meetings/{id}/resume", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"));
        mvc.perform(post("/api/v1/meetings/{id}/end", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ENDED"));
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(post("/api/v1/meetings/{id}/end", MEETING))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(lifecycleService);
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static MeetingDetailResponse detail(MeetingStatus status, Long openPauseAtMs) {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(UUID.randomUUID());
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(LAN);
        meeting.setStatus(status);
        meeting.setScheduledStartAt(STARTED);
        meeting.setStartedAt(STARTED);
        meeting.setAutoEndAt(STARTED.plusSeconds(4 * 3600));
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setVersion(4L);
        if (openPauseAtMs != null) {
            meeting.getPauses().add(new MeetingPause(UUID.randomUUID(), meeting, openPauseAtMs, LAN));
        }
        MeetingParticipant host = new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true);
        meeting.addParticipant(host);
        return MeetingDetailResponse.from(meeting, host, false);
    }
}
