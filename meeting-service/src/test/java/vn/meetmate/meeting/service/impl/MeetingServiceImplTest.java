package vn.meetmate.meeting.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.client.TeamClient.InternalMember;
import vn.meetmate.meeting.client.TeamClient.MeetingDefaults;
import vn.meetmate.meeting.client.TeamClient.TeamFocusPolicy;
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
import vn.meetmate.meeting.dto.request.CreateMeetingRequest;
import vn.meetmate.meeting.dto.request.FocusPolicyInput;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MeetingServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-12-13T04:00:00Z");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID STRANGER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final String KEY = "5f0c7c1e-4b7a-4d55-9a57-0d0b2f0c9e11";

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json().build();
    private MeetingServiceImpl service;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new MeetingServiceImpl(meetings, teamClient, outbox, mock(CallRooms.class), mapper,
                Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        when(teamClient.listMembers(TEAM)).thenReturn(List.of(
                member(MINH, "Minh"), member(LAN, "Lan"), member(HA, "Hà")));
        when(teamClient.meetingDefaults(TEAM)).thenReturn(defaults(true));
        when(meetings.saveAndFlush(any(Meeting.class))).thenAnswer(call -> {
            Meeting meeting = call.getArgument(0);
            meeting.setVersion(0L);
            return meeting;
        });
    }

    @Test
    void schedulesMeetingWithTeamSnapshotAndInvitesWholeTeamByDefault() {
        Instant start = Instant.parse("2026-12-15T02:00:00Z");
        CreateResult result = service.create(ACTOR, request(start, null, null, null), null);

        assertThat(result.created()).isTrue();
        MeetingDetailResponse detail = result.meeting();
        assertThat(detail.status()).isEqualTo(MeetingStatus.SCHEDULED);
        assertThat(detail.teamName()).isEqualTo("Nhóm đồ án MeetMate");
        assertThat(detail.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(detail.llmMode()).isEqualTo(LlmMode.EXTERNAL_API);
        assertThat(detail.transcriptRetentionDays()).isEqualTo(90);
        assertThat(detail.minutesRetentionDays()).isNull();
        assertThat(detail.captureMode()).isEqualTo(CaptureMode.PER_DEVICE);
        assertThat(detail.expectedDurationMinutes()).isEqualTo(60);
        assertThat(detail.termsVersion()).isEqualTo(1);
        assertThat(detail.consentRequired()).isTrue();
        assertThat(detail.opensAt()).isEqualTo(Instant.parse("2026-12-15T01:30:00Z"));
        assertThat(detail.focusPolicy().enabled()).isTrue();
        assertThat(detail.focusPolicy().level()).isEqualTo(FocusLevel.MEDIUM);
        assertThat(detail.focusPolicy().cameraEnabled()).isFalse();
        assertThat(detail.focusPolicy().appExceptions()).containsExactly("figma");
        assertThat(detail.host().userId()).isEqualTo(LAN);
        assertThat(detail.myRole()).isEqualTo(ParticipantRole.HOST);
        assertThat(detail.myStatus()).isEqualTo(ParticipantStatus.INVITED);
        assertThat(detail.agenda()).extracting("position", "title")
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "Demo"),
                        org.assertj.core.groups.Tuple.tuple(2, "Kế hoạch sprint 4"));
        assertThat(detail.invitees()).extracting(ParticipantResponse::userId).containsExactly(LAN, HA, MINH);
        assertThat(detail.invitees()).allMatch(ParticipantResponse::sendsAudio);

        Map<String, Object> payload = capturePayload(detail.meetingId());
        assertThat(payload).containsEntry("meetingId", detail.meetingId())
                .containsEntry("meetingVersion", 0L)
                .containsEntry("teamId", TEAM)
                .containsEntry("teamName", "Nhóm đồ án MeetMate")
                .containsEntry("hostId", LAN)
                .containsEntry("hostName", "Lan")
                .containsEntry("scheduledStartAt", start)
                .containsEntry("expectedDurationMinutes", 60)
                .containsEntry("timezone", "Asia/Ho_Chi_Minh")
                .containsEntry("captureMode", "PER_DEVICE")
                .containsEntry("focusEnabled", true)
                .containsEntry("termsVersion", 1)
                .containsEntry("externalMeetingUrl", "https://meet.google.com/abc-defg-hij")
                .containsEntry("startImmediately", false);
        assertThat(payload.get("inviteeIds")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .containsExactly(LAN, MINH, HA);
    }

    @Test
    void startImmediatelyUsesNowAsStart() {
        CreateResult result = service.create(ACTOR, request(null, null, null, null), null);

        assertThat(result.meeting().scheduledStartAt()).isEqualTo(NOW);
        assertThat(capturePayload(result.meeting().meetingId())).containsEntry("startImmediately", true);
    }

    @Test
    void hostLoopbackOnlyHostSendsAudioAndInviteesAreTheChosenMembers() {
        CreateResult result = service.create(ACTOR, request(null, List.of(HA, HA, LAN), CaptureMode.HOST_LOOPBACK, null),
                null);

        assertThat(result.meeting().invitees()).extracting(ParticipantResponse::userId, ParticipantResponse::sendsAudio)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(LAN, true),
                        org.assertj.core.groups.Tuple.tuple(HA, false));
    }

    @Test
    void rejectsInviteesOutsideTeamWithTheirIds() {
        assertThatThrownBy(() -> service.create(ACTOR, request(null, List.of(HA, STRANGER), null, null), null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVITEE_NOT_TEAM_MEMBER);
                    assertThat(error.getExtra()).containsEntry("userIds", List.of(STRANGER));
                });
        verify(meetings, never()).saveAndFlush(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void creatorOutsideTeamGetsNotFound() {
        when(teamClient.listMembers(TEAM)).thenReturn(List.of(member(MINH, "Minh")));

        assertThatThrownBy(() -> service.create(ACTOR, request(null, null, null, null), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        verify(meetings, never()).saveAndFlush(any());
    }

    @Test
    void cameraNeedsTeamPermission() {
        when(teamClient.meetingDefaults(TEAM)).thenReturn(defaults(false));

        assertThatThrownBy(() -> service.create(ACTOR,
                request(null, null, null, new FocusPolicyInput(null, null, true)), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CAMERA_NOT_ALLOWED_BY_TEAM));
    }

    @Test
    void cameraNeedsFocusMonitoring() {
        assertThatThrownBy(() -> service.create(ACTOR,
                request(null, null, null, new FocusPolicyInput(false, null, true)), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    @Test
    void focusInputOverridesTeamDefaults() {
        CreateResult result = service.create(ACTOR,
                request(null, null, null, new FocusPolicyInput(true, FocusLevel.STRICT, true)), null);

        assertThat(result.meeting().focusPolicy().level()).isEqualTo(FocusLevel.STRICT);
        assertThat(result.meeting().focusPolicy().cameraEnabled()).isTrue();
    }

    @Test
    void rejectsStartMoreThanFiveMinutesAgoBeforeCallingTeamService() {
        assertThatThrownBy(() -> service.create(ACTOR,
                request(NOW.minusSeconds(301), null, null, null), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
        verifyNoInteractions(teamClient);
    }

    @Test
    void acceptsStartWithinFiveMinutesAgo() {
        CreateResult result = service.create(ACTOR, request(NOW.minusSeconds(300), null, null, null), null);

        assertThat(result.created()).isTrue();
    }

    @Test
    void sameKeySameRequestReturnsExistingMeeting() {
        CreateMeetingRequest request = request(null, null, null, null);
        AtomicReference<Meeting> stored = new AtomicReference<>();
        when(meetings.findByHostIdAndIdempotencyKey(LAN, KEY)).thenAnswer(call -> Optional.ofNullable(stored.get()));
        when(meetings.saveAndFlush(any(Meeting.class))).thenAnswer(call -> {
            Meeting meeting = call.getArgument(0);
            meeting.setVersion(0L);
            stored.set(meeting);
            return meeting;
        });
        when(meetings.countCurrentConsents(anyString(), anyString())).thenReturn(1L);

        CreateResult first = service.create(ACTOR, request, KEY.toUpperCase());
        CreateResult second = service.create(ACTOR, request, KEY);

        assertThat(first.created()).isTrue();
        assertThat(stored.get().getIdempotencyKey()).isEqualTo(KEY);
        assertThat(second.created()).isFalse();
        assertThat(second.meeting().meetingId()).isEqualTo(first.meeting().meetingId());
        assertThat(second.meeting().consentRequired()).isFalse();
        verify(teamClient).listMembers(TEAM);
        verify(outbox).append(eq(KafkaTopics.MEETING_SCHEDULED), any(), any(), any());
    }

    @Test
    void sameKeyDifferentRequestIsRejected() {
        AtomicReference<Meeting> stored = new AtomicReference<>();
        when(meetings.findByHostIdAndIdempotencyKey(LAN, KEY)).thenAnswer(call -> Optional.ofNullable(stored.get()));
        when(meetings.saveAndFlush(any(Meeting.class))).thenAnswer(call -> {
            Meeting meeting = call.getArgument(0);
            meeting.setVersion(0L);
            stored.set(meeting);
            return meeting;
        });
        service.create(ACTOR, request(null, null, null, null), KEY);

        assertThatThrownBy(() -> service.create(ACTOR, request(null, List.of(MINH), null, null), KEY))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
    }

    @Test
    void concurrentDuplicateKeyReturnsWinner() {
        AtomicReference<Meeting> stored = new AtomicReference<>();
        when(meetings.findByHostIdAndIdempotencyKey(LAN, KEY)).thenAnswer(call -> Optional.ofNullable(stored.get()));
        when(meetings.saveAndFlush(any(Meeting.class))).thenAnswer(call -> {
            // Giả lập request song song cùng key commit trước: bản của nó xuất hiện trong DB, bản này thua UNIQUE.
            Meeting meeting = call.getArgument(0);
            meeting.setVersion(0L);
            stored.set(meeting);
            throw new DataIntegrityViolationException("uk_meetings_idempotency");
        });

        CreateResult result = service.create(ACTOR, request(null, null, null, null), KEY);

        assertThat(result.created()).isFalse();
        assertThat(result.meeting().meetingId()).isEqualTo(stored.get().getId());
        verifyNoInteractions(outbox);
    }

    /** C18: bản desktop cũ không gửi callMode, cuộc họp vẫn là họp ngoài. */
    @Test
    void callModeDefaultsToExternal() {
        assertThat(service.create(ACTOR, request(null, null, null, null), null).meeting().callMode())
                .isEqualTo(CallMode.EXTERNAL);
    }

    @Test
    void createsInAppCallMeetingWithPerDeviceCapture() {
        var created = service.create(ACTOR, inAppRequest(null, null), null).meeting();
        assertThat(created.callMode()).isEqualTo(CallMode.IN_APP);
        assertThat(created.captureMode()).isEqualTo(CaptureMode.PER_DEVICE);
        assertThat(created.externalMeetingUrl()).isNull();
    }

    @Test
    void rejectsInAppCallWithOtherCaptureModeOrExternalLink() {
        for (CreateMeetingRequest bad : List.of(inAppRequest(CaptureMode.HOST_LOOPBACK, null),
                inAppRequest(CaptureMode.ROOM, null), inAppRequest(null, "https://meet.google.com/abc"))) {
            assertThatThrownBy(() -> service.create(ACTOR, bad, null)).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
        }
        verify(meetings, never()).saveAndFlush(any());
    }

    @Test
    void rejectsNonUuidIdempotencyKey() {
        assertThatThrownBy(() -> service.create(ACTOR, request(null, null, null, null), "abc"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturePayload(UUID meetingId) {
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MEETING_SCHEDULED), eq(meetingId), eq(NOW), fields.capture());
        return fields.getValue();
    }

    private static CreateMeetingRequest request(Instant start, List<UUID> invitees, CaptureMode mode,
                                                FocusPolicyInput focus) {
        return new CreateMeetingRequest(TEAM, "Họp sprint 3", null, start, null, List.of("Demo", "Kế hoạch sprint 4"),
                invitees, mode, null, focus, "https://meet.google.com/abc-defg-hij");
    }

    private static CreateMeetingRequest inAppRequest(CaptureMode mode, String url) {
        return new CreateMeetingRequest(TEAM, "Họp sprint 3", null, null, null, null, null, mode, CallMode.IN_APP,
                null, url);
    }

    private static InternalMember member(UUID userId, String name) {
        return new InternalMember(TEAM, userId, userId.equals(LAN) ? "OWNER" : "MEMBER", name,
                name.toLowerCase() + "@meetmate.local");
    }

    private static MeetingDefaults defaults(boolean cameraAllowed) {
        return new MeetingDefaults(TEAM, "Nhóm đồ án MeetMate", "Asia/Ho_Chi_Minh", LlmMode.EXTERNAL_API, 90, null,
                new TeamFocusPolicy(true, cameraAllowed, FocusLevel.MEDIUM, List.of("figma")));
    }
}
