package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.config.ParticipationProperties;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.config.LifecycleProperties;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.PauseIntervalResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingConsent;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.MeetingPause;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingParticipantRepository;
import vn.meetmate.meeting.repository.MeetingPauseRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MeetingRepository.BookmarkRow;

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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MeetingLifecycleServiceImplTest {
    private static final Instant START = Instant.parse("2026-12-15T02:00:00Z");
    /** 2 phút trước giờ hẹn: đã mở theo V06. */
    private static final Instant NOW = START.minusSeconds(120);
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID NAM = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID STRANGER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Actor HOST = new Actor(LAN, BusinessRole.USER, null);
    private static final Actor MINH_ACTOR = new Actor(MINH, BusinessRole.USER, null);

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
    private final MeetingPauseRepository pauses = mock(MeetingPauseRepository.class);
    private final MeetingConsentRepository consents = mock(MeetingConsentRepository.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final CallRooms callRooms = mock(CallRooms.class);
    private Meeting meeting;
    private final AiClient ai = mock(AiClient.class);

    @BeforeEach
    void setUp() {
        meeting = scheduledMeeting();
        when(ai.audioRetentionDays()).thenReturn(7);
        when(meetings.findByIdForUpdate(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.findById(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, LAN, 1)).thenReturn(Optional.of(
                new MeetingConsent(UUID.randomUUID(), MEETING, LAN, 1, List.of(), NOW.minusSeconds(60))));
        // Cập nhật có điều kiện giả lập trên entity trong bộ nhớ.
        when(meetings.start(eq(MEETING), any(), any())).thenAnswer(call -> {
            if (meeting.getStatus() != MeetingStatus.SCHEDULED) {
                return 0;
            }
            meeting.setStatus(MeetingStatus.LIVE);
            meeting.setStartedAt(call.getArgument(1));
            meeting.setAutoEndAt(call.getArgument(2));
            return bump();
        });
        when(meetings.changeStatus(eq(MEETING), any(), any(), any())).thenAnswer(call -> {
            if (meeting.getStatus() != call.getArgument(1)) {
                return 0;
            }
            meeting.setStatus(call.getArgument(2));
            return bump();
        });
        when(meetings.end(eq(MEETING), any(), any())).thenAnswer(call -> {
            if (meeting.getStatus() != MeetingStatus.LIVE && meeting.getStatus() != MeetingStatus.PAUSED) {
                return 0;
            }
            meeting.setStatus(MeetingStatus.ENDED);
            meeting.setEndedAt(call.getArgument(1));
            meeting.setEndReason(call.getArgument(2));
            return bump();
        });
        when(participants.markAllJoinedLeft(eq(MEETING), any())).thenAnswer(call -> {
            int changed = 0;
            for (MeetingParticipant p : meeting.getParticipants()) {
                if (p.getStatus() == ParticipantStatus.JOINED) {
                    p.setStatus(ParticipantStatus.LEFT);
                    p.setLeftAt(call.getArgument(1));
                    changed++;
                }
            }
            return changed;
        });
        when(pauses.saveAndFlush(any(MeetingPause.class))).thenAnswer(call -> {
            MeetingPause pause = call.getArgument(0);
            if (!meeting.getPauses().contains(pause)) {
                meeting.getPauses().add(pause);
            }
            return pause;
        });
        when(pauses.findByMeetingIdAndResumedAtMsIsNull(MEETING)).thenAnswer(call -> meeting.getPauses().stream()
                .filter(p -> p.getResumedAtMs() == null).findFirst());
        when(meetings.findBookmarks(MEETING.toString())).thenReturn(List.of());
        when(meetings.findMinutesStatus(MEETING.toString())).thenReturn(Optional.empty());
    }

    // UC-MEET-06

    @Test
    void hostStartsMeetingAndPublishesStarted() {
        host().setStatus(ParticipantStatus.JOINED);
        participant(MINH).setStatus(ParticipantStatus.JOINED);
        participant(NAM).setStatus(ParticipantStatus.REMOVED);
        participant(NAM).setRemovedAt(NOW.minusSeconds(3600));

        MeetingDetailResponse detail = service(NOW).start(HOST, MEETING);

        assertThat(detail.status()).isEqualTo(MeetingStatus.LIVE);
        assertThat(detail.startedAt()).isEqualTo(NOW);
        assertThat(detail.autoEndAt()).isEqualTo(NOW.plusSeconds(4 * 3600));
        assertThat(detail.consentRequired()).isFalse();
        Map<String, Object> payload = capture(KafkaTopics.MEETING_STARTED, NOW);
        assertThat(payload).containsEntry("meetingId", MEETING)
                .containsEntry("meetingVersion", 4L)
                .containsEntry("teamId", TEAM)
                .containsEntry("title", "Họp sprint 3")
                .containsEntry("hostId", LAN)
                .containsEntry("timezone", "Asia/Ho_Chi_Minh")
                .containsEntry("startedAt", NOW)
                .containsEntry("autoEndAt", NOW.plusSeconds(4 * 3600))
                .containsEntry("captureMode", "PER_DEVICE")
                .containsEntry("llmMode", "EXTERNAL_API")
                .containsEntry("focusPolicy", Map.of("enabled", true, "level", "MEDIUM", "cameraEnabled", false,
                        "appExceptions", List.of("figma")))
                .doesNotContainKey("teamName");
        assertThat(participantRows(payload)).containsExactly(
                row(LAN, "Lan", "HOST", "JOINED"), row(HA, "Hà", "PARTICIPANT", "INVITED"),
                row(MINH, "Minh", "PARTICIPANT", "JOINED"));
    }

    @Test
    void policyChangeInWaitingRoomRequiresFreshConsentAtStart() {
        host().setStatus(ParticipantStatus.JOINED);
        meeting.setAudioRetentionDays(7);
        when(ai.audioRetentionDays()).thenReturn(0);
        var service = service(NOW);
        assertCode(() -> service.start(HOST, MEETING), ErrorCode.CONSENT_REQUIRED);
        assertThat(meeting.getTermsVersion()).isEqualTo(2);
        assertThat(meeting.getAudioRetentionDays()).isZero();
        assertThat(meeting.getStatus()).isEqualTo(MeetingStatus.SCHEDULED);
        when(consents.findByMeetingIdAndUserIdAndTermsVersion(MEETING, LAN, 2)).thenReturn(Optional.of(
                new MeetingConsent(UUID.randomUUID(), MEETING, LAN, 2, List.of(), NOW)));
        assertThat(service.start(HOST, MEETING).status()).isEqualTo(MeetingStatus.LIVE);
    }

    @Test
    void startErrorsFollowUseCaseOrder() {
        host().setStatus(ParticipantStatus.JOINED);
        assertCode(() -> service(NOW).start(MINH_ACTOR, MEETING), ErrorCode.FORBIDDEN);
        assertCode(() -> service(NOW).start(new Actor(STRANGER, BusinessRole.USER, null), MEETING),
                ErrorCode.NOT_FOUND);

        BusinessException early = catchBusiness(() -> service(START.minusSeconds(31 * 60)).start(HOST, MEETING));
        assertThat(early.getErrorCode()).isEqualTo(ErrorCode.MEETING_NOT_OPEN_YET);
        assertThat(early.getExtra()).containsEntry("opensAt", START.minusSeconds(30 * 60));
        verify(meetings, never()).start(any(), any(), any());
    }

    @Test
    void hostMustConsentAndJoinBeforeStarting() {
        assertCode(() -> service(NOW).start(HOST, MEETING), ErrorCode.HOST_NOT_JOINED);

        host().setStatus(ParticipantStatus.JOINED);
        meeting.setTermsVersion(2); // Chính sách vừa sửa: đồng ý bản 1 hết hiệu lực.
        assertCode(() -> service(NOW).start(HOST, MEETING), ErrorCode.CONSENT_REQUIRED);
        verify(meetings, never()).start(any(), any(), any());
    }

    @Test
    void startingTwiceIsInvalidStateWithCurrentStatus() {
        host().setStatus(ParticipantStatus.JOINED);
        service(NOW).start(HOST, MEETING);

        BusinessException error = catchBusiness(() -> service(NOW).start(HOST, MEETING));
        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
        assertThat(error.getExtra()).containsEntry("currentStatus", "LIVE");
    }

    @Test
    void losingConditionalStartIsInvalidState() {
        host().setStatus(ParticipantStatus.JOINED);
        when(meetings.start(eq(MEETING), any(), any())).thenAnswer(call -> {
            meeting.setStatus(MeetingStatus.CANCELLED);
            return 0;
        });

        assertCode(() -> service(NOW).start(HOST, MEETING), ErrorCode.INVALID_STATE);
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    // UC-MEET-07

    @Test
    void pauseStoresOffsetAndPublishesPaused() {
        live();
        Instant at = START.plusSeconds(1320);

        MeetingDetailResponse detail = service(at).pause(HOST, MEETING);

        assertThat(detail.status()).isEqualTo(MeetingStatus.PAUSED);
        assertThat(detail.pauses()).containsExactly(new PauseIntervalResponse(1_320_000L, null));
        ArgumentCaptor<MeetingPause> saved = ArgumentCaptor.forClass(MeetingPause.class);
        verify(pauses).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getPausedBy()).isEqualTo(LAN);
        assertThat(capture(KafkaTopics.MEETING_PAUSED, at)).containsExactly(Map.entry("meetingId", MEETING),
                Map.entry("meetingVersion", 5L), Map.entry("offsetMs", 1_320_000L), Map.entry("changedBy", LAN));
    }

    @Test
    void resumeClosesOpenPauseAndPublishesResumed() {
        live();
        service(START.plusSeconds(1320)).pause(HOST, MEETING);

        MeetingDetailResponse detail = service(START.plusSeconds(1500)).resume(HOST, MEETING);

        assertThat(detail.status()).isEqualTo(MeetingStatus.LIVE);
        assertThat(detail.pauses()).containsExactly(new PauseIntervalResponse(1_320_000L, 1_500_000L));
        assertThat(capture(KafkaTopics.MEETING_RESUMED, START.plusSeconds(1500)))
                .containsEntry("meetingVersion", 6L)
                .containsEntry("offsetMs", 1_500_000L);
    }

    @Test
    void pauseAndResumeRejectWrongStateAndNonHost() {
        assertCode(() -> service(NOW).pause(HOST, MEETING), ErrorCode.INVALID_STATE);
        assertCode(() -> service(NOW).resume(HOST, MEETING), ErrorCode.INVALID_STATE);
        live();
        assertCode(() -> service(NOW).resume(HOST, MEETING), ErrorCode.INVALID_STATE);
        assertCode(() -> service(NOW).pause(MINH_ACTOR, MEETING), ErrorCode.FORBIDDEN);
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    // UC-MEET-09

    @Test
    void hostEndsMeetingAndPublishesEndedWithEverythingAiNeeds() {
        live();
        host().setStatus(ParticipantStatus.JOINED);
        participant(MINH).setStatus(ParticipantStatus.JOINED);
        // Hà bị bỏ khỏi nhóm giữa cuộc họp, Nam bị bỏ trước khi bắt đầu.
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        participant(HA).setRemovedAt(START.plusSeconds(600));
        meeting.setAudioRetentionDays(0);
        participant(NAM).setStatus(ParticipantStatus.REMOVED);
        participant(NAM).setRemovedAt(START.minusSeconds(600));
        service(START.plusSeconds(1320)).pause(HOST, MEETING);
        UUID bookmarkId = UUID.fromString("99999999-9999-4999-8999-999999999991");
        when(meetings.findBookmarks(MEETING.toString())).thenReturn(List.of(
                bookmarkRow(bookmarkId, 1_800_000L, "Chốt deadline demo", MINH)));
        Instant at = START.plusSeconds(3600);

        MeetingDetailResponse detail = service(at).end(HOST, MEETING);

        assertThat(detail.status()).isEqualTo(MeetingStatus.ENDED);
        assertThat(detail.endReason()).isEqualTo(EndReason.HOST_ENDED);
        assertThat(host().getStatus()).isEqualTo(ParticipantStatus.LEFT);
        assertThat(participant(MINH).getLeftAt()).isEqualTo(at);
        Map<String, Object> payload = capture(KafkaTopics.MEETING_ENDED, at);
        assertThat(payload).containsEntry("meetingVersion", 6L)
                .containsEntry("startedAt", START)
                .containsEntry("endedAt", at)
                .containsEntry("endReason", "HOST_ENDED")
                .containsEntry("transcriptRetentionDays", 90)
                .containsEntry("audioRetentionDays", 0)
                .containsEntry("agenda", List.of("Demo", "Kế hoạch"))
                .containsEntry("recordingId", null)
                .containsKey("focusPolicy");
        assertThat(participantRows(payload)).containsExactly(
                row(LAN, "Lan", "HOST", "LEFT"), row(HA, "Hà", "PARTICIPANT", "REMOVED"),
                row(MINH, "Minh", "PARTICIPANT", "LEFT"));
        assertThat(payload.get("pauses")).isEqualTo(List.of(mapOf("pausedAtMs", 1_320_000L, "resumedAtMs", null)));
        assertThat(payload.get("bookmarks")).isEqualTo(List.of(Map.of("bookmarkId", bookmarkId,
                "offsetMs", 1_800_000L, "note", "Chốt deadline demo", "createdBy", MINH)));
        verify(participants, never()).markLeft(any(), any());
    }

    @Test
    void endingTwiceReturnsCurrentStateWithoutEvent() {
        live();
        service(START.plusSeconds(60)).end(HOST, MEETING);

        MeetingDetailResponse again = service(START.plusSeconds(120)).end(HOST, MEETING);

        assertThat(again.status()).isEqualTo(MeetingStatus.ENDED);
        assertThat(again.endedAt()).isEqualTo(START.plusSeconds(60));
        verify(meetings).end(any(), any(), any());
    }

    @Test
    void endRejectsScheduledAndNonHost() {
        assertCode(() -> service(NOW).end(HOST, MEETING), ErrorCode.INVALID_STATE);
        live();
        assertCode(() -> service(NOW).end(MINH_ACTOR, MEETING), ErrorCode.FORBIDDEN);
    }

    @Test
    void hostLosingRaceToAutoEndGetsEndedMeeting() {
        live();
        when(meetings.end(eq(MEETING), any(), any())).thenAnswer(call -> {
            meeting.setStatus(MeetingStatus.ENDED);
            meeting.setEndedAt(START.plusSeconds(4 * 3600));
            meeting.setEndReason(EndReason.MAX_DURATION);
            return 0;
        });

        MeetingDetailResponse detail = service(START.plusSeconds(4 * 3600)).end(HOST, MEETING);

        assertThat(detail.endReason()).isEqualTo(EndReason.MAX_DURATION);
        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    @Test
    void schedulerEndsOverdueMeetingsWithMaxDuration() {
        live();
        UUID broken = UUID.randomUUID();
        Instant at = START.plusSeconds(4 * 3600 + 10);
        when(meetings.findDueForAutoEnd(any(), anyInt())).thenReturn(List.of(broken.toString(), MEETING.toString()));
        when(meetings.end(eq(broken), any(), any())).thenThrow(new IllegalStateException("db"));

        assertThat(service(at).endOverdueMeetings()).isEqualTo(1);

        verify(meetings).findDueForAutoEnd(LocalDateTime.ofInstant(at, ZoneOffset.UTC), 50);
        assertThat(meeting.getEndReason()).isEqualTo(EndReason.MAX_DURATION);
        assertThat(capture(KafkaTopics.MEETING_ENDED, at)).containsEntry("endReason", "MAX_DURATION");
        verify(callRooms).close(meeting);
    }

    private MeetingLifecycleServiceImpl service(Instant now) {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new MeetingLifecycleServiceImpl(meetings, participants, pauses, consents, outbox, callRooms,
                LifecycleProperties.defaults(), Clock.fixed(now, ZoneOffset.UTC), transactions,
                new MeetingAudioRetention(meetings, ai, ParticipationProperties.defaults(), transactions));
    }

    private int bump() {
        meeting.setVersion(meeting.getVersion() + 1);
        return 1;
    }

    /** Cuộc họp đã LIVE từ START, version 4. */
    private void live() {
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setStartedAt(START);
        meeting.setAutoEndAt(START.plusSeconds(4 * 3600));
        meeting.setVersion(4L);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capture(String topic, Instant at) {
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(topic), eq(MEETING), eq(at), fields.capture());
        return fields.getValue();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> participantRows(Map<String, Object> payload) {
        return (List<Map<String, Object>>) payload.get("participants");
    }

    private static Map<String, Object> row(UUID userId, String name, String role, String status) {
        return Map.of("userId", userId, "displayName", name, "role", role, "status", status, "sendsAudio", true);
    }

    private static Map<String, Object> mapOf(String k1, Object v1, String k2, Object v2) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        return map;
    }

    private static BookmarkRow bookmarkRow(UUID id, long offsetMs, String note, UUID createdBy) {
        return new BookmarkRow() {
            public String getBookmarkId() { return id.toString(); }
            public Long getOffsetMs() { return offsetMs; }
            public String getNote() { return note; }
            public String getCreatedBy() { return createdBy.toString(); }
        };
    }

    private MeetingParticipant host() {
        return participant(LAN);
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

    private static Meeting scheduledMeeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(LAN);
        meeting.setScheduledStartAt(START);
        meeting.setCaptureMode(CaptureMode.PER_DEVICE);
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setFocusAppExceptions(List.of("figma"));
        meeting.setVersion(3L);
        meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), 1, "Demo"));
        meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), 2, "Kế hoạch"));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), NAM, "Nam", ParticipantRole.PARTICIPANT, true));
        return meeting;
    }
}
