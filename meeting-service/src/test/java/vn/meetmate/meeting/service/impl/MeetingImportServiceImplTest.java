package vn.meetmate.meeting.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.client.AiClient.Recording;
import vn.meetmate.meeting.client.AiClient.RecordingStatus;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.client.TeamClient.InternalMember;
import vn.meetmate.meeting.client.TeamClient.MeetingDefaults;
import vn.meetmate.meeting.client.TeamClient.TeamFocusPolicy;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.request.ImportMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.MeetingService.CreateResult;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-31: UC-MEET-10 tạo cuộc họp IMPORT, kiểm bản ghi qua ai-service, phát meeting.ended. */
class MeetingImportServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-12-13T04:00:00Z");
    private static final Instant OCCURRED = Instant.parse("2026-12-12T02:00:00Z");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID OTHER_TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaab");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID STRANGER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID RECORDING = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final String KEY = "5f0c7c1e-4b7a-4d55-9a57-0d0b2f0c9e11";

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final AiClient aiClient = mock(AiClient.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json().build();
    private MeetingImportServiceImpl service;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new MeetingImportServiceImpl(meetings, teamClient, aiClient, outbox, mapper,
                Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        when(teamClient.listMembers(TEAM)).thenReturn(List.of(member(MINH, "Minh"), member(LAN, "Lan"),
                member(HA, "Hà")));
        when(teamClient.meetingDefaults(TEAM)).thenReturn(new MeetingDefaults(TEAM, "Nhóm đồ án MeetMate",
                "Asia/Ho_Chi_Minh", LlmMode.INTERNAL, 90, 365,
                new TeamFocusPolicy(true, true, FocusLevel.STRICT, List.of("figma"))));
        when(aiClient.recording(RECORDING, LAN)).thenReturn(recording(RecordingStatus.READY, LAN, TEAM, 3600));
        when(meetings.saveAndFlush(any(Meeting.class))).thenAnswer(call -> {
            Meeting meeting = call.getArgument(0);
            meeting.setVersion(0L);
            return meeting;
        });
    }

    @Test
    void createsEndedImportMeetingWithoutFocusAndPublishesEnded() {
        CreateResult result = service.importMeeting(ACTOR, request(List.of(HA, LAN), true, OCCURRED), null);

        assertThat(result.created()).isTrue();
        MeetingDetailResponse detail = result.meeting();
        assertThat(detail.status()).isEqualTo(MeetingStatus.ENDED);
        assertThat(detail.captureMode()).isEqualTo(CaptureMode.IMPORT);
        assertThat(detail.startedAt()).isEqualTo(OCCURRED);
        assertThat(detail.endedAt()).isEqualTo(OCCURRED.plusSeconds(3600));
        assertThat(detail.llmMode()).isEqualTo(LlmMode.INTERNAL);
        assertThat(detail.minutesRetentionDays()).isEqualTo(365);
        assertThat(detail.focusPolicy().enabled()).isFalse();
        assertThat(detail.focusPolicy().cameraEnabled()).isFalse();
        assertThat(detail.invitees()).extracting(ParticipantResponse::userId).containsExactly(LAN, HA);
        assertThat(detail.invitees()).extracting(ParticipantResponse::status)
                .containsOnly(ParticipantStatus.INVITED);

        ArgumentCaptor<Meeting> saved = ArgumentCaptor.forClass(Meeting.class);
        verify(meetings).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEndReason()).isEqualTo(EndReason.IMPORTED);
        assertThat(saved.getValue().getRecordingId()).isEqualTo(RECORDING);
        assertThat(saved.getValue().getImportConsentConfirmedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getScheduledStartAt()).isNull();

        Map<String, Object> payload = capturePayload(detail.meetingId());
        assertThat(payload).containsEntry("meetingId", detail.meetingId())
                .containsEntry("meetingVersion", 0L)
                .containsEntry("teamId", TEAM)
                .containsEntry("hostId", LAN)
                .containsEntry("timezone", "Asia/Ho_Chi_Minh")
                .containsEntry("captureMode", "IMPORT")
                .containsEntry("llmMode", "INTERNAL")
                .containsEntry("startedAt", OCCURRED)
                .containsEntry("endedAt", OCCURRED.plusSeconds(3600))
                .containsEntry("endReason", "IMPORTED")
                .containsEntry("transcriptRetentionDays", 90)
                .containsEntry("recordingId", RECORDING);
        assertThat(payload.get("agenda")).asInstanceOf(LIST).containsExactly("Demo");
        assertThat(payload.get("bookmarks")).asInstanceOf(LIST).isEmpty();
        assertThat(payload.get("pauses")).asInstanceOf(LIST).isEmpty();
        assertThat(payload.get("participants")).asInstanceOf(LIST).hasSize(2);
        assertThat(payload.get("focusPolicy")).asInstanceOf(MAP).containsEntry("enabled", false)
                .containsEntry("cameraEnabled", false);
    }

    @Test
    void endedAtNeverPassesNowAndEmptyParticipantsMeansOnlyHost() {
        Instant recent = NOW.minusSeconds(600);
        CreateResult result = service.importMeeting(ACTOR, request(null, true, recent), null);

        assertThat(result.meeting().endedAt()).isEqualTo(NOW);
        assertThat(result.meeting().invitees()).extracting(ParticipantResponse::userId).containsExactly(LAN);
    }

    @Test
    void consentAndOccurredAtAreCheckedBeforeCallingOtherServices() {
        assertThatThrownBy(() -> service.importMeeting(ACTOR, request(null, false, OCCURRED), null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CONSENT_REQUIRED);
                    assertThat(error.getHttpStatus()).isEqualTo(400);
                });
        assertThatThrownBy(() -> service.importMeeting(ACTOR, request(null, true, NOW.plusSeconds(60)), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
        verifyNoInteractions(teamClient, aiClient, outbox);
    }

    @Test
    void notAMemberOrParticipantOutsideTeamIsRejected() {
        Actor stranger = new Actor(STRANGER, BusinessRole.USER, "x@meetmate.local");
        assertThatThrownBy(() -> service.importMeeting(stranger, request(null, true, OCCURRED), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.importMeeting(ACTOR, request(List.of(STRANGER), true, OCCURRED), null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVITEE_NOT_TEAM_MEMBER);
                    assertThat(error.getExtra()).containsEntry("userIds", List.of(STRANGER));
                });
        verifyNoInteractions(aiClient);
    }

    @Test
    void recordingMustBeReadyOwnedAndFromTheSameTeam() {
        for (Recording bad : List.of(recording(RecordingStatus.USED, LAN, TEAM, 60),
                recording(RecordingStatus.READY, MINH, TEAM, 60),
                recording(RecordingStatus.READY, LAN, OTHER_TEAM, 60))) {
            when(aiClient.recording(RECORDING, LAN)).thenReturn(bad);
            assertThatThrownBy(() -> service.importMeeting(ACTOR, request(null, true, OCCURRED), null))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.RECORDING_NOT_READY));
        }
        verify(meetings, never()).saveAndFlush(any());
    }

    @Test
    void recordingAlreadyUsedByAnotherMeetingIsNotReady() {
        when(meetings.existsByRecordingId(RECORDING)).thenReturn(true);

        assertThatThrownBy(() -> service.importMeeting(ACTOR, request(null, true, OCCURRED), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.RECORDING_NOT_READY));
        verify(outbox, never()).append(any(), any(), any(), anyMap());
    }

    @Test
    void replaySameKeyReturnsExistingMeetingAndDifferentBodyIsRejected() {
        CreateResult first = service.importMeeting(ACTOR, request(null, true, OCCURRED), KEY);
        ArgumentCaptor<Meeting> saved = ArgumentCaptor.forClass(Meeting.class);
        verify(meetings).saveAndFlush(saved.capture());
        when(meetings.findByHostIdAndIdempotencyKey(LAN, KEY)).thenReturn(Optional.of(saved.getValue()));

        CreateResult replay = service.importMeeting(ACTOR, request(null, true, OCCURRED), KEY);
        assertThat(replay.created()).isFalse();
        assertThat(replay.meeting().meetingId()).isEqualTo(first.meeting().meetingId());

        assertThatThrownBy(() -> service.importMeeting(ACTOR, request(List.of(HA), true, OCCURRED), KEY))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturePayload(UUID meetingId) {
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MEETING_ENDED), eq(meetingId), eq(NOW), fields.capture());
        return fields.getValue();
    }

    private static ImportMeetingRequest request(List<UUID> participants, boolean consent, Instant occurredAt) {
        return new ImportMeetingRequest(TEAM, "Họp sprint 2 (ghi âm)", occurredAt, participants, List.of("Demo"),
                RECORDING, consent);
    }

    private static Recording recording(RecordingStatus status, UUID owner, UUID team, int seconds) {
        return new Recording(RECORDING, owner, team, status, seconds, 1_000_000L, "m4a", null);
    }

    private static InternalMember member(UUID userId, String name) {
        return new InternalMember(TEAM, userId, userId.equals(LAN) ? "OWNER" : "MEMBER", name,
                name.toLowerCase() + "@meetmate.local");
    }
}
