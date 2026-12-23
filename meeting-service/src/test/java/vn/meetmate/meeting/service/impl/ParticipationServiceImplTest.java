package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.common.TermsSection;
import vn.meetmate.meeting.config.ParticipationProperties;
import vn.meetmate.meeting.dto.request.HeartbeatRequest;
import vn.meetmate.meeting.dto.response.ConsentResponse;
import vn.meetmate.meeting.dto.response.JoinResultResponse;
import vn.meetmate.meeting.dto.response.MeetingTermsResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingConsent;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingParticipantRepository;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ParticipationServiceImplTest {
    /** 40 phút trước giờ hẹn: chưa tới thời điểm mở (V06, 30 phút). */
    private static final Instant START = Instant.parse("2026-12-15T02:00:00Z");
    private static final Instant BEFORE_OPEN = START.minusSeconds(40 * 60);
    private static final Instant AFTER_OPEN = START.minusSeconds(10 * 60);
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID STRANGER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Actor HOST = new Actor(LAN, BusinessRole.USER, null);
    private static final Actor MINH_ACTOR = new Actor(MINH, BusinessRole.USER, null);

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
    private final MeetingConsentRepository consents = mock(MeetingConsentRepository.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private Meeting meeting;
    private final AiClient ai = mock(AiClient.class);

    @BeforeEach
    void setUp() {
        meeting = scheduledMeeting();
        when(ai.audioRetentionDays()).thenReturn(7);
        when(meetings.findByIdForUpdate(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.findById(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.findByIdForShare(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(consents.saveAndFlush(any(MeetingConsent.class))).thenAnswer(call -> call.getArgument(0));
        // Cập nhật có điều kiện giả lập trên entity trong bộ nhớ.
        when(participants.markJoined(any(), any())).thenAnswer(call -> transition(call.getArgument(0),
                List.of(ParticipantStatus.INVITED, ParticipantStatus.LEFT), ParticipantStatus.JOINED,
                call.getArgument(1)));
        when(participants.markLeft(any(), any())).thenAnswer(call -> transition(call.getArgument(0),
                List.of(ParticipantStatus.JOINED), ParticipantStatus.LEFT, call.getArgument(1)));
        when(participants.touchHeartbeat(any(), any())).thenReturn(1);
    }

    // UC-MEET-04 điều khoản

    @Test
    void termsHaveFourSectionsForExternalLlmWithFocusAndCamera() {
        meeting.setCameraEnabled(true);
        MeetingTermsResponse terms = service(AFTER_OPEN).getTerms(MINH_ACTOR, MEETING);

        assertThat(terms.termsVersion()).isEqualTo(2);
        assertThat(terms.sections()).extracting(TermsSection::key).containsExactly(TermsSection.Key.RECORDING,
                TermsSection.Key.TRANSCRIPTION, TermsSection.Key.EXTERNAL_LLM, TermsSection.Key.FOCUS);
        assertThat(body(terms, TermsSection.Key.RECORDING)).contains("7 ngày").contains("Tắt mic MeetMate");
        assertThat(body(terms, TermsSection.Key.TRANSCRIPTION)).contains("90 ngày").contains("không tự xóa");
        assertThat(body(terms, TermsSection.Key.FOCUS)).contains("mức Vừa").contains("có dùng camera")
                .contains("bật hay tắt camera")
                .contains("figma").contains("7 ngày").contains("14 ngày").contains("không thấy tên");
        assertThat(terms.focusPolicy().cameraEnabled()).isTrue();
        assertThat(terms.myConsent()).isNull();
    }

    @Test
    void scheduledChangeInvalidatesOldConsentButLiveAndPausedKeepSnapshot() {
        var service = service(AFTER_OPEN);
        assertThat(service.getTerms(MINH_ACTOR, MEETING).termsVersion()).isEqualTo(2);
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 2))
                .thenReturn(Optional.of(consent(MINH, 2)));
        when(ai.audioRetentionDays()).thenReturn(30);
        assertCode(() -> service.consent(MINH_ACTOR, MEETING, 2), ErrorCode.TERMS_OUTDATED);
        assertCode(() -> service.join(MINH_ACTOR, MEETING), ErrorCode.CONSENT_REQUIRED);
        var terms = service.getTerms(MINH_ACTOR, MEETING);
        assertThat(terms.termsVersion()).isEqualTo(3);
        assertThat(terms.myConsent()).isNull();
        assertThat(body(terms, TermsSection.Key.RECORDING)).contains("30 ngày");
        service.consent(MINH_ACTOR, MEETING, 3);
        when(ai.audioRetentionDays()).thenThrow(new AssertionError("Không gọi AI khi đã bắt đầu"));
        for (MeetingStatus status : List.of(MeetingStatus.LIVE, MeetingStatus.PAUSED)) {
            meeting.setStatus(status);
            assertThat(body(service.getTerms(MINH_ACTOR, MEETING), TermsSection.Key.RECORDING)).contains("30 ngày");
            assertThat(meeting.getTermsVersion()).isEqualTo(3);
        }
    }

    @Test
    void internalLlmWithoutFocusOmitsThoseSections() {
        meeting.setLlmMode(LlmMode.INTERNAL);
        meeting.setFocusEnabled(false);
        meeting.setCaptureMode(CaptureMode.HOST_LOOPBACK);
        MeetingTermsResponse terms = service(AFTER_OPEN).getTerms(MINH_ACTOR, MEETING);

        assertThat(terms.sections()).extracting(TermsSection::key)
                .containsExactly(TermsSection.Key.RECORDING, TermsSection.Key.TRANSCRIPTION);
        assertThat(body(terms, TermsSection.Key.RECORDING)).contains("âm thanh hệ thống");
        assertThat(body(terms, TermsSection.Key.TRANSCRIPTION)).contains("model nội bộ");
    }

    /** C18: điều khoản cuộc họp gọi trong MeetMate nói rõ LiveKit, và không hứa "không thấy hình". */
    @Test
    void inAppCallTermsExplainLiveKitAndDropTheNoVideoPromise() {
        meeting.setCameraEnabled(true);
        meeting.setCallMode(CallMode.IN_APP);
        MeetingTermsResponse terms = service(AFTER_OPEN).getTerms(MINH_ACTOR, MEETING);

        assertThat(terms.sections()).extracting(TermsSection::key).containsExactly(TermsSection.Key.RECORDING,
                TermsSection.Key.TRANSCRIPTION, TermsSection.Key.EXTERNAL_LLM, TermsSection.Key.CALL,
                TermsSection.Key.FOCUS);
        assertThat(body(terms, TermsSection.Key.CALL)).contains("LiveKit").contains("không ghi hình");
        assertThat(body(terms, TermsSection.Key.RECORDING)).contains("\"Tắt mic\"").doesNotContain("Tắt mic MeetMate");
        assertThat(body(terms, TermsSection.Key.FOCUS)).doesNotContain("không thấy hình")
                .doesNotContain("Ảnh camera và tên cửa sổ không rời máy bạn")
                .contains("kể cả khi bạn tắt camera của cuộc gọi");
    }

    @Test
    void termsCarryCallersCurrentConsent() {
        MeetingConsent consent = consent(MINH, 2);
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 2)).thenReturn(Optional.of(consent));

        MeetingTermsResponse terms = service(AFTER_OPEN).getTerms(MINH_ACTOR, MEETING);

        assertThat(terms.myConsent()).isEqualTo(ConsentResponse.from(consent));
    }

    @Test
    void removedParticipantCannotReadTerms() {
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        participant(HA).setRemovedAt(AFTER_OPEN);

        assertCode(() -> service(AFTER_OPEN).getTerms(new Actor(HA, BusinessRole.USER, null), MEETING),
                ErrorCode.NOT_FOUND);
    }

    // UC-MEET-04 đồng ý

    @Test
    void consentStoresSnapshotOfCurrentTerms() {
        ConsentResponse result = service(AFTER_OPEN).consent(MINH_ACTOR, MEETING, 2);

        ArgumentCaptor<MeetingConsent> saved = ArgumentCaptor.forClass(MeetingConsent.class);
        verify(consents).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTermsSnapshot()).extracting(TermsSection::key)
                .contains(TermsSection.Key.RECORDING, TermsSection.Key.FOCUS);
        assertThat(result.meetingId()).isEqualTo(MEETING);
        assertThat(result.userId()).isEqualTo(MINH);
        assertThat(result.termsVersion()).isEqualTo(2);
        assertThat(result.consentedAt()).isEqualTo(AFTER_OPEN);
        verify(meetings).findByIdForShare(MEETING);
    }

    @Test
    void repeatedConsentReturnsExistingOne() {
        MeetingConsent existing = consent(MINH, 2);
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 2)).thenReturn(Optional.of(existing));

        ConsentResponse result = service(AFTER_OPEN).consent(MINH_ACTOR, MEETING, 2);

        assertThat(result).isEqualTo(ConsentResponse.from(existing));
        verify(consents, never()).saveAndFlush(any());
    }

    @Test
    void outdatedTermsVersionIsRejected() {
        assertCode(() -> service(AFTER_OPEN).consent(MINH_ACTOR, MEETING, 1), ErrorCode.TERMS_OUTDATED);
        assertCode(() -> service(AFTER_OPEN).consent(MINH_ACTOR, MEETING, 3), ErrorCode.TERMS_OUTDATED);
        verify(consents, never()).saveAndFlush(any());
    }

    @Test
    void consentOnFinishedMeetingIsInvalidState() {
        meeting.setStatus(MeetingStatus.CANCELLED);

        BusinessException error = catchBusiness(() -> service(AFTER_OPEN).consent(MINH_ACTOR, MEETING, 2));
        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
        assertThat(error.getExtra()).containsEntry("currentStatus", "CANCELLED");
    }

    @Test
    void strangerCannotConsent() {
        assertCode(() -> service(AFTER_OPEN).consent(new Actor(STRANGER, BusinessRole.USER, null), MEETING, 2),
                ErrorCode.NOT_FOUND);
    }

    @Test
    void concurrentConsentReturnsTheWinningRow() {
        MeetingConsent winner = consent(MINH, 2);
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 2))
                .thenReturn(Optional.empty(), Optional.of(winner));
        when(consents.saveAndFlush(any(MeetingConsent.class)))
                .thenThrow(new DataIntegrityViolationException("uk_meeting_consents_version"));

        assertThat(service(AFTER_OPEN).consent(MINH_ACTOR, MEETING, 2)).isEqualTo(ConsentResponse.from(winner));
    }

    // UC-MEET-05 vào phòng

    @Test
    void joinMovesInvitedToJoinedAndPublishesJoined() {
        givenConsent(MINH);

        JoinResultResponse result = service(AFTER_OPEN).join(MINH_ACTOR, MEETING);

        MeetingParticipant minh = participant(MINH);
        assertThat(minh.getStatus()).isEqualTo(ParticipantStatus.JOINED);
        assertThat(result.meeting().myStatus()).isEqualTo(ParticipantStatus.JOINED);
        assertThat(result.meeting().consentRequired()).isFalse();
        assertThat(result.sendsAudio()).isTrue();
        assertThat(result.audioWsPath()).isEqualTo("/ws/audio");
        assertThat(result.topics()).containsExactly("/topic/meetings/" + MEETING + "/transcript",
                "/topic/meetings/" + MEETING + "/state");
        assertThat(result.heartbeatIntervalSeconds()).isEqualTo(30);
        assertThat(capturePayload(KafkaTopics.PARTICIPANT_JOINED, AFTER_OPEN))
                .containsExactly(Map.entry("meetingId", MEETING), Map.entry("userId", MINH),
                        Map.entry("displayName", "Minh"), Map.entry("meetingStatus", "SCHEDULED"));
        verify(meetings).findByIdForShare(MEETING);
    }

    @Test
    void rejoinAfterLeavingPublishesAgainWithLiveStatus() {
        givenConsent(MINH);
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setStartedAt(START);
        participant(MINH).setStatus(ParticipantStatus.LEFT);

        service(START.plusSeconds(600)).join(MINH_ACTOR, MEETING);

        assertThat(participant(MINH).getStatus()).isEqualTo(ParticipantStatus.JOINED);
        assertThat(capturePayload(KafkaTopics.PARTICIPANT_JOINED, START.plusSeconds(600)))
                .containsEntry("meetingStatus", "LIVE");
    }

    @Test
    void joinWhileJoinedReturns200WithoutEvent() {
        givenConsent(MINH);
        participant(MINH).setStatus(ParticipantStatus.JOINED);

        JoinResultResponse result = service(AFTER_OPEN).join(MINH_ACTOR, MEETING);

        assertThat(result.meeting().myStatus()).isEqualTo(ParticipantStatus.JOINED);
        verify(participants).touchHeartbeat(participant(MINH).getId(), AFTER_OPEN);
        verify(participants, never()).markJoined(any(), any());
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void joinWithoutCurrentConsentIsRejected() {
        // Đồng ý termsVersion cũ không còn hiệu lực (BR-MEET-05).
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, MINH, 1))
                .thenReturn(Optional.of(consent(MINH, 1)));

        assertCode(() -> service(AFTER_OPEN).join(MINH_ACTOR, MEETING), ErrorCode.CONSENT_REQUIRED);
        verify(participants, never()).markJoined(any(), any());
    }

    @Test
    void hostMustConsentToo() {
        assertCode(() -> service(AFTER_OPEN).join(HOST, MEETING), ErrorCode.CONSENT_REQUIRED);
    }

    @Test
    void joinBeforeOpeningTimeCarriesOpensAt() {
        givenConsent(MINH);

        BusinessException error = catchBusiness(() -> service(BEFORE_OPEN).join(MINH_ACTOR, MEETING));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.MEETING_NOT_OPEN_YET);
        assertThat(error.getExtra()).containsEntry("opensAt", START.minusSeconds(30 * 60));
    }

    @Test
    void joinExactlyAtOpeningTimeIsAllowed() {
        givenConsent(MINH);

        service(START.minusSeconds(30 * 60)).join(MINH_ACTOR, MEETING);

        assertThat(participant(MINH).getStatus()).isEqualTo(ParticipantStatus.JOINED);
    }

    @Test
    void pausedMeetingCanBeJoinedBeforeScheduledTime() {
        givenConsent(MINH);
        meeting.setStatus(MeetingStatus.PAUSED);
        meeting.setStartedAt(BEFORE_OPEN);

        service(BEFORE_OPEN).join(MINH_ACTOR, MEETING);

        assertThat(participant(MINH).getStatus()).isEqualTo(ParticipantStatus.JOINED);
    }

    @Test
    void joinFinishedMeetingIsInvalidState() {
        givenConsent(MINH);
        meeting.setStatus(MeetingStatus.ENDED);

        assertCode(() -> service(AFTER_OPEN).join(MINH_ACTOR, MEETING), ErrorCode.INVALID_STATE);
    }

    @Test
    void removedOrStrangerGets404() {
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        participant(HA).setRemovedAt(AFTER_OPEN);

        assertCode(() -> service(AFTER_OPEN).join(new Actor(HA, BusinessRole.USER, null), MEETING),
                ErrorCode.NOT_FOUND);
        assertCode(() -> service(AFTER_OPEN).join(new Actor(STRANGER, BusinessRole.USER, null), MEETING),
                ErrorCode.NOT_FOUND);
    }

    @Test
    void nonHostDoesNotSendAudioInHostLoopback() {
        givenConsent(MINH);
        meeting.setCaptureMode(CaptureMode.HOST_LOOPBACK);
        participant(MINH).setSendsAudio(false);

        JoinResultResponse result = service(AFTER_OPEN).join(MINH_ACTOR, MEETING);

        assertThat(result.sendsAudio()).isFalse();
        assertThat(result.audioWsPath()).isNull();
    }

    // UC-MEET-05 heartbeat, rời phòng

    @Test
    void heartbeatTouchesJoinedParticipant() {
        participant(MINH).setStatus(ParticipantStatus.JOINED);

        service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, null);

        verify(participants).touchHeartbeat(participant(MINH).getId(), AFTER_OPEN);
    }

    @Test
    void heartbeatPublishesMediaOnlyWhenChanged() {
        participant(MINH).setStatus(ParticipantStatus.JOINED);
        HeartbeatRequest media = new HeartbeatRequest(false, true);
        when(participants.updateMedia(participant(MINH).getId(), false, true)).thenReturn(1, 0);

        service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, media);
        service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, media);
        service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, null);

        verify(outbox, times(1)).append(KafkaTopics.PARTICIPANT_MEDIA_CHANGED, MEETING, AFTER_OPEN,
                Map.of("meetingId", MEETING, "userId", MINH, "micOn", false, "cameraOn", true,
                        "meetingStatus", meeting.getStatus().name()));
        verify(participants, times(2)).updateMedia(any(), anyBoolean(), anyBoolean());
    }

    @Test
    void mediaIsHiddenOnceTheParticipantLeft() {
        MeetingParticipant minh = participant(MINH);
        minh.setMicOn(true);
        minh.setCameraOn(true);
        minh.setStatus(ParticipantStatus.JOINED);
        assertThat(ParticipantResponse.from(minh).micOn()).isTrue();
        assertThat(ParticipantResponse.from(minh).cameraOn()).isTrue();

        minh.setStatus(ParticipantStatus.LEFT);
        assertThat(ParticipantResponse.from(minh).micOn()).isFalse();
        assertThat(ParticipantResponse.from(minh).cameraOn()).isFalse();
    }

    @Test
    void heartbeatWhenNotJoinedIsInvalidState() {
        assertCode(() -> service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, null), ErrorCode.INVALID_STATE);
        verify(participants, never()).touchHeartbeat(any(), any());
    }

    @Test
    void heartbeatLosingRaceWithTimeoutIsInvalidState() {
        participant(MINH).setStatus(ParticipantStatus.JOINED);
        when(participants.touchHeartbeat(any(), any())).thenReturn(0);

        assertCode(() -> service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, null), ErrorCode.INVALID_STATE);
    }

    @Test
    void heartbeatOnEndedMeetingCarriesCurrentStatus() {
        participant(MINH).setStatus(ParticipantStatus.JOINED);
        meeting.setStatus(MeetingStatus.ENDED);

        BusinessException error = catchBusiness(() -> service(AFTER_OPEN).heartbeat(MINH_ACTOR, MEETING, null));
        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
        assertThat(error.getExtra()).containsEntry("currentStatus", "ENDED");
    }

    @Test
    void leavePublishesLeftWithReasonLeft() {
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setStartedAt(START);
        participant(MINH).setStatus(ParticipantStatus.JOINED);

        service(AFTER_OPEN).leave(MINH_ACTOR, MEETING);

        assertThat(participant(MINH).getStatus()).isEqualTo(ParticipantStatus.LEFT);
        assertThat(participant(MINH).getLeftAt()).isEqualTo(AFTER_OPEN);
        assertThat(capturePayload(KafkaTopics.PARTICIPANT_LEFT, AFTER_OPEN))
                .containsExactly(Map.entry("meetingId", MEETING), Map.entry("userId", MINH),
                        Map.entry("reason", "LEFT"), Map.entry("meetingStatus", "LIVE"));
    }

    @Test
    void leaveWhenNotJoinedDoesNothing() {
        participant(MINH).setStatus(ParticipantStatus.LEFT);

        service(AFTER_OPEN).leave(MINH_ACTOR, MEETING);
        service(AFTER_OPEN).leave(new Actor(HA, BusinessRole.USER, null), MEETING);

        verify(participants, never()).markLeft(any(), any());
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void leaveAfterMeetingEndedOnlyChangesStatus() {
        meeting.setStatus(MeetingStatus.ENDED);
        participant(MINH).setStatus(ParticipantStatus.JOINED);

        service(AFTER_OPEN).leave(MINH_ACTOR, MEETING);

        assertThat(participant(MINH).getStatus()).isEqualTo(ParticipantStatus.LEFT);
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void strangerCannotLeave() {
        assertCode(() -> service(AFTER_OPEN).leave(new Actor(STRANGER, BusinessRole.USER, null), MEETING),
                ErrorCode.NOT_FOUND);
    }

    @Test
    void participantsListHostFirstWithoutRemoved() {
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        participant(HA).setRemovedAt(AFTER_OPEN);
        participant(MINH).setStatus(ParticipantStatus.JOINED);
        participant(MINH).setLastJoinedAt(AFTER_OPEN);

        List<ParticipantResponse> list = service(AFTER_OPEN).listParticipants(MINH_ACTOR, MEETING);

        assertThat(list).extracting(ParticipantResponse::userId).containsExactly(LAN, MINH);
        assertThat(list.get(1).status()).isEqualTo(ParticipantStatus.JOINED);
        assertThat(list.get(1).joinedAt()).isEqualTo(AFTER_OPEN);
    }

    // UC-MEET-05 A4 quá hạn heartbeat

    @Test
    void staleParticipantIsMarkedLeftWithConnectionTimeout() {
        Instant now = START.plusSeconds(3600);
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setStartedAt(START);
        MeetingParticipant minh = participant(MINH);
        minh.setStatus(ParticipantStatus.JOINED);
        when(participants.findTimedOutIds(any(), anyInt())).thenReturn(List.of(minh.getId().toString()));
        when(participants.findById(minh.getId())).thenReturn(Optional.of(minh));
        when(participants.markTimedOut(minh.getId(), now.minusSeconds(120), now)).thenReturn(1);

        assertThat(service(now).expireStaleParticipants()).isEqualTo(1);

        verify(participants).findTimedOutIds(LocalDateTime.ofInstant(now.minusSeconds(120), ZoneOffset.UTC), 100);
        assertThat(capturePayload(KafkaTopics.PARTICIPANT_LEFT, now))
                .containsEntry("userId", MINH)
                .containsEntry("reason", "CONNECTION_TIMEOUT")
                .containsEntry("meetingStatus", "LIVE");
    }

    @Test
    void heartbeatWinningRaceSkipsEvent() {
        MeetingParticipant minh = participant(MINH);
        when(participants.findTimedOutIds(any(), anyInt())).thenReturn(List.of(minh.getId().toString()));
        when(participants.findById(minh.getId())).thenReturn(Optional.of(minh));
        when(participants.markTimedOut(any(), any(), any())).thenReturn(0);

        assertThat(service(AFTER_OPEN).expireStaleParticipants()).isZero();
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void endedMeetingIsSkippedAndOneFailureDoesNotStopTheBatch() {
        MeetingParticipant minh = participant(MINH);
        UUID broken = UUID.randomUUID();
        meeting.setStatus(MeetingStatus.ENDED);
        when(participants.findTimedOutIds(any(), anyInt()))
                .thenReturn(List.of(broken.toString(), minh.getId().toString()));
        when(participants.findById(broken)).thenThrow(new IllegalStateException("db"));
        when(participants.findById(minh.getId())).thenReturn(Optional.of(minh));

        assertThat(service(AFTER_OPEN).expireStaleParticipants()).isZero();
        verify(participants, never()).markTimedOut(any(), any(), any());
    }

    private ParticipationServiceImpl service(Instant now) {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ParticipationProperties properties = ParticipationProperties.defaults();
        return new ParticipationServiceImpl(meetings, participants, consents, new MeetingTermsBuilder(properties),
                outbox, properties, Clock.fixed(now, ZoneOffset.UTC), transactions,
                new MeetingAudioRetention(meetings, ai, properties, transactions));
    }

    private int transition(UUID participantId, List<ParticipantStatus> from, ParticipantStatus to, Instant at) {
        MeetingParticipant participant = meeting.getParticipants().stream()
                .filter(p -> p.getId().equals(participantId)).findFirst().orElseThrow();
        if (!from.contains(participant.getStatus())) {
            return 0;
        }
        participant.setStatus(to);
        if (to == ParticipantStatus.JOINED) {
            participant.setLastJoinedAt(at);
            participant.setLastHeartbeatAt(at);
        } else {
            participant.setLeftAt(at);
        }
        return 1;
    }

    private void givenConsent(UUID userId) {
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, userId, 2))
                .thenReturn(Optional.of(consent(userId, 2)));
    }

    private static MeetingConsent consent(UUID userId, int termsVersion) {
        return new MeetingConsent(UUID.randomUUID(), MEETING, userId, termsVersion, List.of(),
                Instant.parse("2026-12-14T08:00:00Z"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturePayload(String topic, Instant at) {
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(topic), eq(MEETING), eq(at), fields.capture());
        return fields.getValue();
    }

    private static String body(MeetingTermsResponse terms, TermsSection.Key key) {
        return terms.sections().stream().filter(s -> s.key() == key).findFirst().orElseThrow().body();
    }

    private MeetingParticipant participant(UUID userId) {
        return meeting.getParticipants().stream().filter(p -> p.getUserId().equals(userId)).findFirst().orElseThrow();
    }

    private static BusinessException catchBusiness(Runnable call) {
        try {
            call.run();
        } catch (BusinessException error) {
            return error;
        }
        throw new AssertionError("Expected BusinessException");
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    /** Cuộc họp SCHEDULED, termsVersion 2 (đã sửa chính sách một lần), bật giám sát mức Vừa. */
    private static Meeting scheduledMeeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(LAN);
        meeting.setScheduledStartAt(START);
        meeting.setTermsVersion(2);
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setFocusAppExceptions(List.of("figma"));
        meeting.setVersion(4L);
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true));
        return meeting;
    }
}
