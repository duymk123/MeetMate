package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.response.InternalMeetingResponse;
import vn.meetmate.meeting.dto.response.InternalParticipantResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingConsent;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InternalMeetingServiceImplTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Instant STARTED = Instant.parse("2026-12-15T02:00:00Z");

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MeetingConsentRepository consents = mock(MeetingConsentRepository.class);
    private InternalMeetingServiceImpl service;
    private Meeting meeting;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new InternalMeetingServiceImpl(meetings, consents, transactions);
        meeting = liveMeeting();
        when(meetings.findById(MEETING)).thenReturn(Optional.of(meeting));
        when(meetings.findById(MINH)).thenReturn(Optional.empty());
    }

    @Test
    void meetingIncludesRemovedParticipantsWithStatus() {
        InternalMeetingResponse response = service.getMeeting(MEETING);

        assertThat(response.status()).isEqualTo(MeetingStatus.LIVE);
        assertThat(response.teamId()).isEqualTo(TEAM);
        assertThat(response.startedAt()).isEqualTo(STARTED);
        assertThat(response.focusPolicy().appExceptions()).containsExactly("figma");
        assertThat(response.agenda()).extracting("title").containsExactly("Demo");
        assertThat(response.participants()).extracting("userId", "status").containsExactly(
                org.assertj.core.groups.Tuple.tuple(LAN, ParticipantStatus.JOINED),
                org.assertj.core.groups.Tuple.tuple(HA, ParticipantStatus.REMOVED),
                org.assertj.core.groups.Tuple.tuple(MINH, ParticipantStatus.INVITED));
    }

    @Test
    void missingMeetingIsNotFound() {
        assertThatThrownBy(() -> service.getMeeting(MINH)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.getParticipant(MINH, LAN)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void participantRightsUseCurrentTermsVersion() {
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, LAN, 2)).thenReturn(Optional.of(
                new MeetingConsent(UUID.randomUUID(), MEETING, LAN, 2, List.of(), STARTED.minusSeconds(60))));
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 2)).thenReturn(Optional.empty());

        InternalParticipantResponse host = service.getParticipant(MEETING, LAN);
        InternalParticipantResponse minh = service.getParticipant(MEETING, MINH);

        assertThat(host).isEqualTo(new InternalParticipantResponse(MEETING, TEAM, LAN, "Lan",
                ParticipantRole.HOST, ParticipantStatus.JOINED, MeetingStatus.LIVE, true, true));
        assertThat(minh.consentValid()).isFalse();
        assertThat(minh.sendsAudio()).isFalse();
    }

    @Test
    void removedParticipantIsStillReturned() {
        assertThat(service.getParticipant(MEETING, HA).status()).isEqualTo(ParticipantStatus.REMOVED);
    }

    @Test
    void notInvitedIsNotAParticipant() {
        UUID stranger = UUID.randomUUID();
        assertThatThrownBy(() -> service.getParticipant(MEETING, stranger))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_A_PARTICIPANT));
    }

    @Test
    void viewableMapsIds() {
        when(meetings.findViewableIds(TEAM.toString(), LAN.toString())).thenReturn(List.of(MEETING.toString()));

        assertThat(service.viewableMeetings(TEAM, LAN).meetingIds()).containsExactly(MEETING);
    }

    private static Meeting liveMeeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(LAN);
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setScheduledStartAt(STARTED);
        meeting.setStartedAt(STARTED);
        meeting.setCaptureMode(CaptureMode.HOST_LOOPBACK);
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setFocusAppExceptions(List.of("figma"));
        meeting.setTermsVersion(2);
        meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), 1, "Demo"));
        MeetingParticipant host = new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true);
        host.setStatus(ParticipantStatus.JOINED);
        meeting.addParticipant(host);
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT,
                false));
        MeetingParticipant ha = new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, false);
        ha.setStatus(ParticipantStatus.REMOVED);
        ha.setRemovedAt(STARTED.plusSeconds(60));
        meeting.addParticipant(ha);
        return meeting;
    }
}
