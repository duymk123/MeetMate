package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.client.TeamClient.InternalMember;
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
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.dto.request.MeetingListRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingSummaryResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingListFilter;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MeetingSummaryRow;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** UC-MEET-03: danh sách và chi tiết cuộc họp ở service. */
class MeetingListServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-16T04:00:00Z");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Actor MINH_ACTOR = new Actor(MINH, BusinessRole.USER, null);

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private MeetingServiceImpl service;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new MeetingServiceImpl(meetings, teamClient, mock(OutboxWriter.class), mock(CallRooms.class),
                Jackson2ObjectMapperBuilder.json().build(), Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        when(meetings.findSummaries(any(), any())).thenAnswer(call -> new PageImpl<>(
                List.of(row(true, false), row(false, false)), call.getArgument(1), 2));
    }

    @Test
    void myMeetingsUseDefaultSortAndOnlyInvited() {
        Page<MeetingSummaryResponse> page = service.listMine(MINH_ACTOR, null, request(List.of(), 0, 20, null));

        Captured captured = captureQuery();
        assertThat(captured.filter()).isEqualTo(new MeetingListFilter(MINH, null, false, List.of(), null, null, null));
        assertThat(captured.pageable().getPageNumber()).isZero();
        assertThat(captured.pageable().getPageSize()).isEqualTo(20);
        assertThat(captured.pageable().getSort()).isEqualTo(Sort.by(Sort.Direction.ASC, "scheduledStartAt"));
        assertThat(page.getTotalElements()).isEqualTo(2);
        verifyNoInteractions(teamClient);
    }

    @Test
    void summaryMapsAccessAndConsentPerViewer() {
        Page<MeetingSummaryResponse> page = service.listMine(MINH_ACTOR, null, request(List.of(), 0, 20, null));

        MeetingSummaryResponse invited = page.getContent().get(0);
        assertThat(invited.access()).isEqualTo(MeetingAccess.INVITED);
        assertThat(invited.consentRequired()).isTrue();
        assertThat(invited.host().userId()).isEqualTo(LAN);
        assertThat(invited.host().displayName()).isEqualTo("Lan");
        MeetingSummaryResponse minutesOnly = page.getContent().get(1);
        assertThat(minutesOnly.access()).isEqualTo(MeetingAccess.MINUTES_ONLY);
        assertThat(minutesOnly.consentRequired()).isFalse();
    }

    @Test
    void filtersAreTrimmedAndPassedThrough() {
        Instant from = Instant.parse("2026-12-14T17:00:00Z");
        Instant to = Instant.parse("2026-12-21T17:00:00Z");
        service.listMine(MINH_ACTOR, TEAM, new MeetingListRequest(List.of(MeetingStatus.LIVE, MeetingStatus.PAUSED),
                from, to, "  sprint  ", 2, 50, Sort.by(Sort.Direction.DESC, "createdAt")));

        Captured captured = captureQuery();
        assertThat(captured.filter()).isEqualTo(new MeetingListFilter(MINH, TEAM, false,
                List.of(MeetingStatus.LIVE, MeetingStatus.PAUSED), from, to, "sprint"));
        assertThat(captured.pageable().getOffset()).isEqualTo(100);
        assertThat(captured.pageable().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    @Test
    void teamListChecksMembershipAndIncludesMinutesOnlyForEnded() {
        when(teamClient.getMember(TEAM, MINH)).thenReturn(new InternalMember(TEAM, MINH, "MEMBER", "Minh", null));

        service.listTeam(MINH_ACTOR, TEAM, request(List.of(MeetingStatus.ENDED), 0, 20, null));
        service.listTeam(MINH_ACTOR, TEAM, request(List.of(), 0, 20, null));
        service.listTeam(MINH_ACTOR, TEAM, request(List.of(MeetingStatus.SCHEDULED), 0, 20, null));

        ArgumentCaptor<MeetingListFilter> filters = ArgumentCaptor.forClass(MeetingListFilter.class);
        verify(meetings, times(3)).findSummaries(filters.capture(), any());
        assertThat(filters.getAllValues()).extracting(MeetingListFilter::includeMinutesOnly)
                .containsExactly(true, true, false);
        assertThat(filters.getAllValues()).extracting(MeetingListFilter::teamId).containsOnly(TEAM);
        verify(teamClient, times(3)).getMember(TEAM, MINH);
    }

    @Test
    void nonMemberGetsNotFoundWithoutQuery() {
        when(teamClient.getMember(TEAM, MINH)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Team not found"));

        assertThatThrownBy(() -> service.listTeam(MINH_ACTOR, TEAM, request(List.of(), 0, 20, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        verify(meetings, never()).findSummaries(any(), any());
    }

    @Test
    void invalidParamsAreRejectedBeforeCallingTeamService() {
        assertValidation(request(List.of(), 0, 51, null), "size: must be between 1 and 50");
        assertValidation(request(List.of(), 0, 0, null), "size: must be between 1 and 50");
        assertValidation(request(List.of(), -1, 20, null), "page: must be greater than or equal to 0");
        assertValidation(request(List.of(), 0, 20, Sort.by("title")), "sort: must be one of scheduledStartAt, createdAt");
        assertValidation(new MeetingListRequest(List.of(), null, null, "x".repeat(101), 0, 20, null),
                "q: size must be at most 100");
        Instant at = Instant.parse("2026-12-14T00:00:00Z");
        assertValidation(new MeetingListRequest(List.of(), at, at, null, 0, 20, null), "from: must be before to");
        verifyNoInteractions(teamClient);
        verify(meetings, never()).findSummaries(any(), any());
    }

    @Test
    void detailForInviteeHasMinutesStatusAndConsent() {
        Meeting meeting = meeting();
        when(meetings.findById(MEETING)).thenReturn(Optional.of(meeting));
        when(meetings.findMinutesStatus(MEETING.toString())).thenReturn(Optional.of("PUBLISHED"));
        when(meetings.countCurrentConsents(MEETING.toString(), MINH.toString())).thenReturn(1L);

        MeetingDetailResponse detail = service.get(MINH_ACTOR, MEETING);

        assertThat(detail.myRole()).isEqualTo(ParticipantRole.PARTICIPANT);
        assertThat(detail.myStatus()).isEqualTo(ParticipantStatus.INVITED);
        assertThat(detail.consentRequired()).isFalse();
        assertThat(detail.minutesStatus()).isEqualTo(MinutesStatus.PUBLISHED);
        assertThat(detail.access()).isEqualTo(MeetingAccess.INVITED);
        assertThat(detail.host().displayName()).isEqualTo("Lan");
        assertThat(detail.invitees()).extracting(p -> p.userId()).containsExactly(LAN, MINH);
        verifyNoInteractions(teamClient);
    }

    @Test
    void detailIsNotFoundForRemovedStrangerOrMissingMeeting() {
        Meeting meeting = meeting();
        when(meetings.findById(MEETING)).thenReturn(Optional.of(meeting));

        assertNotFound(() -> service.get(new Actor(HA, BusinessRole.USER, null), MEETING));
        assertNotFound(() -> service.get(new Actor(UUID.randomUUID(), BusinessRole.ADMIN, null), MEETING));
        assertNotFound(() -> service.get(MINH_ACTOR, UUID.randomUUID()));
    }

    private void assertValidation(MeetingListRequest request, String message) {
        assertThatThrownBy(() -> service.listTeam(MINH_ACTOR, TEAM, request))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
                    assertThat(error.getMessage()).isEqualTo(message);
                });
    }

    private static void assertNotFound(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    private record Captured(MeetingListFilter filter, Pageable pageable) {
    }

    private Captured captureQuery() {
        ArgumentCaptor<MeetingListFilter> filter = ArgumentCaptor.forClass(MeetingListFilter.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(meetings).findSummaries(filter.capture(), pageable.capture());
        return new Captured(filter.getValue(), pageable.getValue());
    }

    private static MeetingListRequest request(List<MeetingStatus> statuses, int page, int size, Sort sort) {
        return new MeetingListRequest(statuses, null, null, null, page, size, sort);
    }

    private static MeetingSummaryRow row(boolean invited, boolean consented) {
        return new MeetingSummaryRow(UUID.randomUUID(), TEAM, "Nhóm đồ án MeetMate", "Họp sprint 3",
                invited ? MeetingStatus.SCHEDULED : MeetingStatus.ENDED, CaptureMode.PER_DEVICE,
                Instant.parse("2026-12-17T02:00:00Z"), null, null, "Asia/Ho_Chi_Minh", LAN, "Lan", invited, consented,
                ProcessingStatus.NOT_STARTED, invited ? null : MinutesStatus.PUBLISHED);
    }

    /** Lan chủ trì, Minh được mời, Hà đã bị bỏ (REMOVED). */
    private static Meeting meeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(LAN);
        meeting.setScheduledStartAt(Instant.parse("2026-12-17T02:00:00Z"));
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setFocusAppExceptions(List.of());
        meeting.setVersion(2L);
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true));
        MeetingParticipant ha = new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true);
        ha.setStatus(ParticipantStatus.REMOVED);
        ha.setRemovedAt(NOW);
        meeting.addParticipant(ha);
        return meeting;
    }
}
