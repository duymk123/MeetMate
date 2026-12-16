package vn.meetmate.meeting.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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
import vn.meetmate.meeting.common.MeetingAccess;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.request.MeetingListRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingSummaryResponse;
import vn.meetmate.meeting.dto.response.PersonRef;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.MeetingService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET danh sách và chi tiết cuộc họp (UC-MEET-03). */
@WebMvcTest(MeetingController.class)
@Import({SecurityConfig.class, MeetingListControllerTest.Config.class})
class MeetingListControllerTest {
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MeetingService meetingService;

    @Test
    void myMeetingsParsesFiltersAndReturnsSpringPage() throws Exception {
        when(meetingService.listMine(eq(ACTOR), isNull(), any())).thenReturn(
                new PageImpl<>(List.of(summary()), PageRequest.of(1, 10), 11));
        ArgumentCaptor<MeetingListRequest> captor = ArgumentCaptor.forClass(MeetingListRequest.class);

        mvc.perform(get("/api/v1/meetings/me").with(user())
                        .param("status", "LIVE").param("status", "PAUSED")
                        .param("from", "2026-12-14T00:00:00+07:00").param("to", "2026-12-21T00:00:00Z")
                        .param("q", "sprint").param("page", "1").param("size", "10")
                        .param("sort", "createdAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.content[0].host.displayName").value("Lan"))
                .andExpect(jsonPath("$.content[0].access").value("INVITED"))
                .andExpect(jsonPath("$.content[0].consentRequired").value(true))
                .andExpect(jsonPath("$.content[0].scheduledStartAt").value("2026-12-15T02:00:00Z"))
                .andExpect(jsonPath("$.content[0].minutesStatus").isEmpty())
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.size").value(10))
                .andExpect(jsonPath("$.page.totalElements").value(11))
                .andExpect(jsonPath("$.page.totalPages").value(2));

        verify(meetingService).listMine(eq(ACTOR), isNull(), captor.capture());
        MeetingListRequest request = captor.getValue();
        assertThat(request.statuses()).containsExactly(MeetingStatus.LIVE, MeetingStatus.PAUSED);
        assertThat(request.from()).isEqualTo(Instant.parse("2026-12-13T17:00:00Z"));
        assertThat(request.to()).isEqualTo(Instant.parse("2026-12-21T00:00:00Z"));
        assertThat(request.q()).isEqualTo("sprint");
        assertThat(request.page()).isEqualTo(1);
        assertThat(request.size()).isEqualTo(10);
        assertThat(request.sort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    @Test
    void myMeetingsDefaultsAndOptionalTeam() throws Exception {
        when(meetingService.listMine(eq(ACTOR), eq(TEAM), any())).thenReturn(new PageImpl<>(List.of()));
        ArgumentCaptor<MeetingListRequest> captor = ArgumentCaptor.forClass(MeetingListRequest.class);

        mvc.perform(get("/api/v1/meetings/me").with(user()).param("teamId", TEAM.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty());

        verify(meetingService).listMine(eq(ACTOR), eq(TEAM), captor.capture());
        assertThat(captor.getValue().statuses()).isEmpty();
        assertThat(captor.getValue().page()).isZero();
        assertThat(captor.getValue().size()).isEqualTo(20);
        assertThat(captor.getValue().sort().isUnsorted()).isTrue();
    }

    @Test
    void teamMeetingsRequireTeamId() throws Exception {
        mvc.perform(get("/api/v1/meetings").with(user()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("teamId: is required"));
        verifyNoInteractions(meetingService);
    }

    @Test
    void unknownStatusIsRejected() throws Exception {
        mvc.perform(get("/api/v1/meetings").with(user()).param("teamId", TEAM.toString()).param("status", "DONE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(meetingService);
    }

    @Test
    void teamMeetingsShowMinutesOnlyRows() throws Exception {
        MeetingSummaryResponse minutesOnly = new MeetingSummaryResponse(MEETING, TEAM, "Nhóm đồ án MeetMate",
                "Họp sprint 2", MeetingStatus.ENDED, CaptureMode.PER_DEVICE, Instant.parse("2026-12-08T02:00:00Z"),
                Instant.parse("2026-12-08T02:05:00Z"), Instant.parse("2026-12-08T03:00:00Z"), "Asia/Ho_Chi_Minh",
                new PersonRef(UUID.randomUUID(), "Minh", null), MeetingAccess.MINUTES_ONLY, false,
                ProcessingStatus.COMPLETED, MinutesStatus.PUBLISHED);
        when(meetingService.listTeam(eq(ACTOR), eq(TEAM), any())).thenReturn(new PageImpl<>(List.of(minutesOnly)));

        mvc.perform(get("/api/v1/meetings").with(user()).param("teamId", TEAM.toString()).param("status", "ENDED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].access").value("MINUTES_ONLY"))
                .andExpect(jsonPath("$.content[0].minutesStatus").value("PUBLISHED"))
                .andExpect(jsonPath("$.content[0].processingStatus").value("COMPLETED"));
    }

    @Test
    void nonMemberGets404AndTeamOutageGets503() throws Exception {
        when(meetingService.listTeam(eq(ACTOR), eq(TEAM), any()))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Team not found"))
                .thenThrow(new BusinessException(ErrorCode.TEAM_SERVICE_UNAVAILABLE, "Team service unavailable"));

        mvc.perform(get("/api/v1/meetings").with(user()).param("teamId", TEAM.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/v1/meetings").with(user()).param("teamId", TEAM.toString()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("TEAM_SERVICE_UNAVAILABLE"));
    }

    @Test
    void detailReturnsViewerFields() throws Exception {
        when(meetingService.get(ACTOR, MEETING)).thenReturn(detail());

        mvc.perform(get("/api/v1/meetings/{id}", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.myRole").value("HOST"))
                .andExpect(jsonPath("$.myStatus").value("INVITED"))
                .andExpect(jsonPath("$.minutesStatus").value("DRAFT"))
                .andExpect(jsonPath("$.invitees[0].displayName").value("Lan"));
    }

    @Test
    void detailOfUninvitedMeetingIs404() throws Exception {
        when(meetingService.get(ACTOR, MEETING)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));

        mvc.perform(get("/api/v1/meetings/{id}", MEETING).with(user()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(get("/api/v1/meetings/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        verifyNoInteractions(meetingService);
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static MeetingSummaryResponse summary() {
        return new MeetingSummaryResponse(MEETING, TEAM, "Nhóm đồ án MeetMate", "Họp sprint 3",
                MeetingStatus.SCHEDULED, CaptureMode.PER_DEVICE, Instant.parse("2026-12-15T02:00:00Z"), null, null,
                "Asia/Ho_Chi_Minh", new PersonRef(LAN, "Lan", null), MeetingAccess.INVITED, true,
                ProcessingStatus.NOT_STARTED, null);
    }

    private static MeetingDetailResponse detail() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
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
        meeting.setFocusAppExceptions(List.of());
        meeting.setVersion(0L);
        MeetingParticipant host = new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true);
        meeting.addParticipant(host);
        return MeetingDetailResponse.from(meeting, host, false, MinutesStatus.DRAFT);
    }
}
