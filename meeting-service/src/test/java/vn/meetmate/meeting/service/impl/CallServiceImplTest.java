package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.LiveKitClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingConsent;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UC-MEET-05 A7: ai được cấp vé gọi video. */
class CallServiceImplTest {
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final Actor ACTOR = new Actor(MINH, BusinessRole.USER, null);
    private static final Instant EXPIRES = Instant.parse("2026-12-23T03:10:00Z");

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MeetingConsentRepository consents = mock(MeetingConsentRepository.class);
    private final LiveKitClient liveKit = mock(LiveKitClient.class);
    private CallServiceImpl service;
    private Meeting meeting;
    private MeetingParticipant minh;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new CallServiceImpl(meetings, consents, liveKit, transactions);
        meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setCallMode(CallMode.IN_APP);
        meeting.setTermsVersion(2);
        minh = new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true);
        minh.setStatus(ParticipantStatus.JOINED);
        meeting.addParticipant(minh);
        when(meetings.findById(MEETING)).thenReturn(Optional.of(meeting));
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 2))
                .thenReturn(Optional.of(mock(MeetingConsent.class)));
        when(liveKit.ticket(MEETING, MINH))
                .thenReturn(new LiveKitClient.Ticket("wss://test.livekit.cloud", "jwt", EXPIRES));
    }

    /** Gọi được từ lúc vào phòng, kể cả chưa bắt đầu hoặc đang tạm dừng ghi. */
    @Test
    void joinedPersonGetsTicketWhileTheRoomIsOpen() {
        for (MeetingStatus status : new MeetingStatus[]{MeetingStatus.SCHEDULED, MeetingStatus.LIVE,
                MeetingStatus.PAUSED}) {
            meeting.setStatus(status);
            var ticket = service.issueToken(ACTOR, MEETING);
            assertThat(ticket.url()).isEqualTo("wss://test.livekit.cloud");
            assertThat(ticket.token()).isEqualTo("jwt");
            assertThat(ticket.expiresAt()).isEqualTo(EXPIRES);
        }
    }

    @Test
    void refusesFinishedExternalOrNotJoined() {
        meeting.setStatus(MeetingStatus.ENDED);
        refused(ErrorCode.INVALID_STATE);
        meeting.setStatus(MeetingStatus.CANCELLED);
        refused(ErrorCode.INVALID_STATE);
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setCallMode(CallMode.EXTERNAL);
        refused(ErrorCode.INVALID_STATE);
        meeting.setCallMode(CallMode.IN_APP);
        minh.setStatus(ParticipantStatus.LEFT);
        refused(ErrorCode.INVALID_STATE);
    }

    @Test
    void hidesMeetingFromRemovedPeopleAndStrangers() {
        minh.setStatus(ParticipantStatus.REMOVED);
        refused(ErrorCode.NOT_FOUND);
        when(meetings.findById(MEETING)).thenReturn(Optional.empty());
        refused(ErrorCode.NOT_FOUND);
    }

    @Test
    void needsConsentToTheCurrentTerms() {
        meeting.setTermsVersion(3);
        refused(ErrorCode.CONSENT_REQUIRED);
    }

    private void refused(ErrorCode code) {
        assertThatThrownBy(() -> service.issueToken(ACTOR, MEETING)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
        verify(liveKit, never()).ticket(any(), any());
    }
}
