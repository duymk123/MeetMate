package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import vn.meetmate.meeting.dto.request.FocusPolicyInput;
import vn.meetmate.meeting.dto.request.UpdateMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MeetingUpdateCancelTest {
    private static final Instant NOW = Instant.parse("2026-12-13T04:00:00Z");
    private static final Instant START = Instant.parse("2026-12-15T02:00:00Z");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID NAM = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID STRANGER = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Actor HOST = new Actor(LAN, BusinessRole.USER, null);
    private static final long VERSION = 3;

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final CallRooms callRooms = mock(CallRooms.class);
    private MeetingServiceImpl service;
    private Meeting meeting;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new MeetingServiceImpl(meetings, teamClient, outbox, callRooms,
                Jackson2ObjectMapperBuilder.json().build(), Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        meeting = scheduledMeeting();
        when(meetings.findById(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.saveAndFlush(any(Meeting.class))).thenAnswer(call -> {
            Meeting saved = call.getArgument(0);
            saved.setVersion(saved.getVersion() + 1);
            return saved;
        });
        when(meetings.countCurrentConsents(anyString(), anyString())).thenReturn(0L);
        when(teamClient.listMembers(TEAM)).thenReturn(List.of(member(LAN, "Lan"), member(MINH, "Minh"),
                member(HA, "Hà"), member(NAM, "Nam")));
        when(teamClient.meetingDefaults(TEAM)).thenReturn(defaults(true));
    }

    @Test
    void reschedulingAndChangingFocusBumpsTermsAndPublishesUpdated() {
        Instant newStart = START.plusSeconds(3600);
        MeetingDetailResponse detail = service.update(HOST, MEETING, request()
                .start(newStart).focus(new FocusPolicyInput(null, FocusLevel.STRICT, null)).build());

        assertThat(detail.scheduledStartAt()).isEqualTo(newStart);
        assertThat(detail.termsVersion()).isEqualTo(2);
        assertThat(detail.focusPolicy().level()).isEqualTo(FocusLevel.STRICT);
        assertThat(detail.consentRequired()).isTrue();
        assertThat(detail.version()).isEqualTo(VERSION + 1);

        Map<String, Object> payload = captureUpdated();
        assertThat(payload).containsEntry("meetingId", MEETING)
                .containsEntry("meetingVersion", VERSION + 1)
                .containsEntry("changedFields", List.of("scheduledStartAt", "focusPolicy"))
                .containsEntry("scheduledStartAt", newStart)
                .containsEntry("previousScheduledStartAt", START)
                .containsEntry("inviteeIds", List.of(LAN, HA, MINH))
                .containsEntry("addedInviteeIds", List.of())
                .containsEntry("removedInviteeIds", List.of())
                .containsEntry("termsVersion", 2)
                .containsEntry("termsChanged", true)
                .containsEntry("updatedBy", LAN)
                .containsEntry("teamName", "Nhóm đồ án MeetMate")
                .containsEntry("timezone", "Asia/Ho_Chi_Minh");
        verifyNoInteractions(teamClient);
    }

    /** C18: đổi nơi họp là đổi điều khoản; người đang chờ trong cuộc gọi bị ngắt khi chuyển sang họp ngoài. */
    @Test
    void switchingCallModeBumpsTermsAndClosesTheRoomWhenLeavingInApp() {
        meeting.setExternalMeetingUrl(null);
        assertThat(service.update(HOST, MEETING, request().call(CallMode.IN_APP).build()).termsVersion()).isEqualTo(2);
        assertThat(captureUpdated()).containsEntry("changedFields", List.of("callMode"))
                .containsEntry("termsChanged", true);
        verifyNoInteractions(callRooms);

        assertThat(service.update(HOST, MEETING, request().call(CallMode.EXTERNAL).version(VERSION + 1).build())
                .callMode()).isEqualTo(CallMode.EXTERNAL);
        verify(callRooms).close(MEETING);
    }

    @Test
    void inAppCallKeepsPerDeviceCaptureAndNoExternalLink() {
        meeting.setExternalMeetingUrl(null);
        meeting.setCallMode(CallMode.IN_APP);
        for (UpdateMeetingRequest bad : List.of(request().capture(CaptureMode.ROOM).build(),
                request().url(Optional.of("https://meet.google.com/abc")).build())) {
            assertThatThrownBy(() -> service.update(HOST, MEETING, bad)).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
            meeting.setCaptureMode(CaptureMode.PER_DEVICE);
            meeting.setExternalMeetingUrl(null);
        }
        verify(meetings, never()).saveAndFlush(any());
    }

    @Test
    void removedInviteeLeavesTheCall() {
        meeting.setExternalMeetingUrl(null);
        meeting.setCallMode(CallMode.IN_APP);
        service.update(HOST, MEETING, request().invitees(List.of(MINH)).build());
        verify(callRooms).remove(meeting, HA);
        verify(callRooms, never()).remove(meeting, MINH);
    }

    @Test
    void titleOnlyChangeKeepsTermsAndHasNoPreviousStart() {
        service.update(HOST, MEETING, request().title("Họp sprint 4").build());

        assertThat(meeting.getTermsVersion()).isEqualTo(1);
        assertThat(meeting.getUpdatedAt()).isEqualTo(NOW);
        assertThat(captureUpdated()).containsEntry("changedFields", List.of("title"))
                .containsEntry("previousScheduledStartAt", null)
                .containsEntry("termsChanged", false);
    }

    @Test
    void inviteeListIsFullListAfterEditAndHostIsKept() {
        MeetingDetailResponse detail = service.update(HOST, MEETING, request().invitees(List.of(MINH, NAM)).build());

        assertThat(detail.invitees()).extracting(ParticipantResponse::userId).containsExactly(LAN, MINH, NAM);
        MeetingParticipant ha = participant(HA);
        assertThat(ha.getStatus()).isEqualTo(ParticipantStatus.REMOVED);
        assertThat(ha.getRemovedAt()).isEqualTo(NOW);
        assertThat(captureUpdated()).containsEntry("changedFields", List.of("inviteeIds"))
                .containsEntry("addedInviteeIds", List.of(NAM))
                .containsEntry("removedInviteeIds", List.of(HA))
                .containsEntry("termsChanged", false);
    }

    @Test
    void reinvitingRemovedParticipantReusesTheRow() {
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        participant(HA).setRemovedAt(NOW.minusSeconds(60));

        service.update(HOST, MEETING, request().invitees(List.of(MINH, HA)).build());

        assertThat(meeting.getParticipants()).hasSize(3);
        assertThat(participant(HA).getStatus()).isEqualTo(ParticipantStatus.INVITED);
        assertThat(participant(HA).getRemovedAt()).isNull();
        assertThat(captureUpdated()).containsEntry("addedInviteeIds", List.of(HA));
    }

    @Test
    void emptyInviteeListLeavesOnlyHost() {
        MeetingDetailResponse detail = service.update(HOST, MEETING, request().invitees(List.of()).build());

        assertThat(detail.invitees()).extracting(ParticipantResponse::userId).containsExactly(LAN);
        assertThat(captureUpdated()).containsEntry("removedInviteeIds", List.of(MINH, HA));
    }

    @Test
    void inviteeOutsideTeamIsRejectedBeforeWriting() {
        assertThatThrownBy(() -> service.update(HOST, MEETING, request().invitees(List.of(MINH, STRANGER)).build()))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVITEE_NOT_TEAM_MEMBER);
                    assertThat(error.getExtra()).containsEntry("userIds", List.of(STRANGER));
                });
        verify(meetings, never()).saveAndFlush(any());
        assertThat(participant(HA).getStatus()).isEqualTo(ParticipantStatus.INVITED);
    }

    @Test
    void roomModeOnlyHostSendsAudio() {
        MeetingDetailResponse detail = service.update(HOST, MEETING, request().capture(CaptureMode.ROOM).build());

        assertThat(detail.invitees()).extracting(ParticipantResponse::userId, ParticipantResponse::sendsAudio)
                .containsExactly(tuple(LAN, true), tuple(HA, false), tuple(MINH, false));
        assertThat(detail.termsVersion()).isEqualTo(2);
        assertThat(captureUpdated()).containsEntry("changedFields", List.of("captureMode"))
                .containsEntry("termsChanged", true);
    }

    @Test
    void turningCameraOnChecksTeamPolicy() {
        when(teamClient.meetingDefaults(TEAM)).thenReturn(defaults(false));

        assertThatThrownBy(() -> service.update(HOST, MEETING,
                request().focus(new FocusPolicyInput(null, null, true)).build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CAMERA_NOT_ALLOWED_BY_TEAM));
        verify(meetings, never()).saveAndFlush(any());
    }

    @Test
    void cameraAlreadyOnDoesNotCallTeamService() {
        meeting.setCameraEnabled(true);

        service.update(HOST, MEETING, request().focus(new FocusPolicyInput(null, null, true)).title("Mới").build());

        verifyNoInteractions(teamClient);
    }

    @Test
    void disablingFocusWhileCameraOnIsRejected() {
        meeting.setCameraEnabled(true);

        assertThatThrownBy(() -> service.update(HOST, MEETING,
                request().focus(new FocusPolicyInput(false, null, null)).build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    @Test
    void agendaIsRewrittenInPlace() {
        service.update(HOST, MEETING, request().agenda(List.of("Demo mới")).build());

        assertThat(meeting.getAgenda()).extracting(AgendaItem::getPosition, AgendaItem::getTitle)
                .containsExactly(tuple(1, "Demo mới"));

        service.update(HOST, MEETING, request().version(VERSION + 1).agenda(List.of("A", "B", "C")).build());

        assertThat(meeting.getAgenda()).extracting(AgendaItem::getPosition, AgendaItem::getTitle)
                .containsExactly(tuple(1, "A"), tuple(2, "B"), tuple(3, "C"));
    }

    @Test
    void externalUrlNullClearsAndAbsentKeeps() {
        service.update(HOST, MEETING, request().title("Khác").build());
        assertThat(meeting.getExternalMeetingUrl()).isEqualTo("https://meet.google.com/abc-defg-hij");

        service.update(HOST, MEETING, request().version(VERSION + 1).url(Optional.empty()).build());
        assertThat(meeting.getExternalMeetingUrl()).isNull();
    }

    @Test
    void noChangeWritesNothing() {
        MeetingDetailResponse detail = service.update(HOST, MEETING, request()
                .title("Họp sprint 3").start(START).capture(CaptureMode.PER_DEVICE).invitees(List.of(MINH, HA)).build());

        assertThat(detail.version()).isEqualTo(VERSION);
        verify(meetings, never()).saveAndFlush(any());
        verifyNoInteractions(outbox);
    }

    @Test
    void staleVersionIsConcurrentUpdate() {
        assertThatThrownBy(() -> service.update(HOST, MEETING, request().version(VERSION - 1).title("Khác").build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CONCURRENT_UPDATE));
        verifyNoInteractions(teamClient);
    }

    @Test
    void liveMeetingIsInvalidState() {
        meeting.setStatus(MeetingStatus.LIVE);
        meeting.setStartedAt(NOW);

        assertThatThrownBy(() -> service.update(HOST, MEETING, request().title("Khác").build()))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
                    assertThat(error.getExtra()).containsEntry("currentStatus", "LIVE");
                });
    }

    @Test
    void participantWhoIsNotHostIsForbiddenAndOutsiderGetsNotFound() {
        assertThatThrownBy(() -> service.update(new Actor(MINH, BusinessRole.USER, null), MEETING,
                request().title("Khác").build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.update(new Actor(STRANGER, BusinessRole.USER, null), MEETING,
                request().title("Khác").build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void movingStartIntoThePastIsRejected() {
        assertThatThrownBy(() -> service.update(HOST, MEETING, request().start(NOW.minusSeconds(301)).build()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    @Test
    void cancelPublishesCancelledWithActiveInvitees() {
        participant(HA).setStatus(ParticipantStatus.REMOVED);
        participant(HA).setRemovedAt(NOW);
        when(meetings.cancel(MEETING, LAN, "Dời sang tuần sau", NOW, MeetingStatus.SCHEDULED, MeetingStatus.CANCELLED))
                .thenAnswer(call -> {
                    meeting.setStatus(MeetingStatus.CANCELLED);
                    meeting.setCancelledAt(NOW);
                    meeting.setCancelledBy(LAN);
                    meeting.setCancelReason("Dời sang tuần sau");
                    meeting.setVersion(VERSION + 1);
                    return 1;
                });

        MeetingDetailResponse detail = service.cancel(HOST, MEETING, "Dời sang tuần sau");

        assertThat(detail.status()).isEqualTo(MeetingStatus.CANCELLED);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MEETING_CANCELLED), eq(MEETING), eq(NOW), fields.capture());
        assertThat(fields.getValue()).containsEntry("meetingVersion", VERSION + 1)
                .containsEntry("scheduledStartAt", START)
                .containsEntry("inviteeIds", List.of(LAN, MINH))
                .containsEntry("reason", "Dời sang tuần sau")
                .containsEntry("cancelledBy", LAN)
                .containsEntry("hostId", LAN);
    }

    @Test
    void blankReasonIsStoredAsNull() {
        when(meetings.cancel(eq(MEETING), eq(LAN), isNull(), eq(NOW), any(), any())).thenReturn(1);

        service.cancel(HOST, MEETING, "  ");

        verify(meetings).cancel(MEETING, LAN, null, NOW, MeetingStatus.SCHEDULED, MeetingStatus.CANCELLED);
    }

    @Test
    void cancellingCancelledMeetingIsInvalidState() {
        meeting.setStatus(MeetingStatus.CANCELLED);
        meeting.setCancelledAt(NOW);

        assertThatThrownBy(() -> service.cancel(HOST, MEETING, null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
                    assertThat(error.getExtra()).containsEntry("currentStatus", "CANCELLED");
                });
        verify(meetings, never()).cancel(any(), any(), any(), any(), any(), any());
        verifyNoInteractions(outbox);
    }

    @Test
    void losingTheCancelRaceIsInvalidStateWithoutEvent() {
        when(meetings.cancel(any(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            meeting.setStatus(MeetingStatus.LIVE);
            meeting.setStartedAt(NOW);
            return 0;
        });

        assertThatThrownBy(() -> service.cancel(HOST, MEETING, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getExtra()).containsEntry("currentStatus", "LIVE"));
        verifyNoInteractions(outbox);
    }

    @Test
    void onlyHostCancels() {
        assertThatThrownBy(() -> service.cancel(new Actor(HA, BusinessRole.USER, null), MEETING, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> captureUpdated() {
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MEETING_UPDATED), eq(MEETING), eq(NOW), fields.capture());
        return fields.getValue();
    }

    private MeetingParticipant participant(UUID userId) {
        return meeting.getParticipants().stream().filter(p -> p.getUserId().equals(userId)).findFirst().orElseThrow();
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
        meeting.setExternalMeetingUrl("https://meet.google.com/abc-defg-hij");
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusEnabled(true);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setFocusAppExceptions(List.of("figma"));
        meeting.setVersion(VERSION);
        meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), 1, "Demo"));
        meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), 2, "Kế hoạch"));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true));
        return meeting;
    }

    private static InternalMember member(UUID userId, String name) {
        return new InternalMember(TEAM, userId, userId.equals(LAN) ? "OWNER" : "MEMBER", name, null);
    }

    private static MeetingDefaults defaults(boolean cameraAllowed) {
        return new MeetingDefaults(TEAM, "Nhóm đồ án MeetMate", "Asia/Ho_Chi_Minh", LlmMode.EXTERNAL_API, 90, null,
                new TeamFocusPolicy(true, cameraAllowed, FocusLevel.MEDIUM, List.of("figma")));
    }

    private static Builder request() {
        return new Builder();
    }

    /** Dựng UpdateMeetingRequest, mặc định chỉ có version hiện tại. */
    private static final class Builder {
        private String title;
        private Instant start;
        private List<String> agenda;
        private List<UUID> invitees;
        private CaptureMode capture;
        private CallMode call;
        private FocusPolicyInput focus;
        private Optional<String> url;
        private long version = VERSION;

        Builder title(String value) { title = value; return this; }
        Builder start(Instant value) { start = value; return this; }
        Builder agenda(List<String> value) { agenda = value; return this; }
        Builder invitees(List<UUID> value) { invitees = value; return this; }
        Builder capture(CaptureMode value) { capture = value; return this; }
        Builder call(CallMode value) { call = value; return this; }
        Builder focus(FocusPolicyInput value) { focus = value; return this; }
        Builder url(Optional<String> value) { url = value; return this; }
        Builder version(long value) { version = value; return this; }

        UpdateMeetingRequest build() {
            return new UpdateMeetingRequest(title, null, start, null, agenda, invitees, capture, call, focus, url,
                    version);
        }
    }
}
