package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.messaging.ProcessedEventClaimer;
import vn.meetmate.meeting.messaging.event.TeamMemberRemoved;
import vn.meetmate.meeting.repository.MeetingParticipantRepository;
import vn.meetmate.meeting.repository.MeetingRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** NEN-MEET-01 với message mẫu docs/kafka/samples/team.member-removed.json (Hà rời nhóm). */
class TeamMembershipServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-12-15T03:40:00Z");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MeetingParticipantRepository participants = mock(MeetingParticipantRepository.class);
    private final ProcessedEventClaimer claimer = mock(ProcessedEventClaimer.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final CallRooms callRooms = mock(CallRooms.class);
    private final MeetingLifecycleServiceImpl lifecycle = mock(MeetingLifecycleServiceImpl.class);
    private final Map<UUID, Meeting> store = new HashMap<>();
    private TeamMembershipServiceImpl service;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new TeamMembershipServiceImpl(meetings, participants, claimer, outbox, callRooms, lifecycle,
                Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        when(claimer.claim(any())).thenReturn(true);
        when(meetings.findByIdForShare(any())).thenAnswer(call -> Optional.ofNullable(store.get(call.<UUID>getArgument(0))));
        when(meetings.findById(any())).thenAnswer(call -> Optional.ofNullable(store.get(call.<UUID>getArgument(0))));
        // Truy vấn và cập nhật có điều kiện giả lập trên dữ liệu trong bộ nhớ.
        when(participants.findOpenMeetingIdsOfMember(eq(TEAM), any())).thenAnswer(call -> store.values().stream()
                .filter(m -> m.getStatus() == MeetingStatus.SCHEDULED || m.getStatus() == MeetingStatus.LIVE
                        || m.getStatus() == MeetingStatus.PAUSED)
                .filter(m -> m.getParticipants().stream().anyMatch(p -> p.getUserId().equals(call.getArgument(1))
                        && p.getStatus() != ParticipantStatus.REMOVED))
                .map(Meeting::getId).sorted().toList());
        when(participants.markRemoved(any(), any())).thenAnswer(call -> store.values().stream()
                .flatMap(m -> m.getParticipants().stream())
                .filter(p -> p.getId().equals(call.getArgument(0)) && p.getStatus() != ParticipantStatus.REMOVED)
                .peek(p -> {
                    p.setStatus(ParticipantStatus.REMOVED);
                    p.setRemovedAt(call.getArgument(1));
                })
                .count() == 1 ? 1 : 0);
        when(meetings.touch(any(), any(), eq(MeetingStatus.SCHEDULED))).thenAnswer(call -> {
            Meeting meeting = store.get(call.<UUID>getArgument(0));
            if (meeting.getStatus() != MeetingStatus.SCHEDULED) {
                return 0;
            }
            meeting.setVersion(meeting.getVersion() + 1);
            return 1;
        });
        when(meetings.cancel(any(), any(), any(), any(), eq(MeetingStatus.SCHEDULED), eq(MeetingStatus.CANCELLED)))
                .thenAnswer(call -> {
                    Meeting meeting = store.get(call.<UUID>getArgument(0));
                    if (meeting.getStatus() != MeetingStatus.SCHEDULED) {
                        return 0;
                    }
                    meeting.setStatus(MeetingStatus.CANCELLED);
                    meeting.setCancelledBy(call.getArgument(1));
                    meeting.setCancelledAt(call.getArgument(3));
                    meeting.setVersion(meeting.getVersion() + 1);
                    return 1;
                });
    }

    @Test
    void scheduledMeetingDropsMemberAndPublishesMeetingUpdated() {
        Meeting meeting = meeting(MeetingStatus.SCHEDULED, LAN);

        assertThat(service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.REMOVED_BY_OWNER, LAN))).isEqualTo(1);

        assertThat(participant(meeting, HA).getStatus()).isEqualTo(ParticipantStatus.REMOVED);
        assertThat(participant(meeting, HA).getRemovedAt()).isEqualTo(NOW);
        verify(callRooms).remove(meeting, HA);
        assertThat(participant(meeting, MINH).getStatus()).isEqualTo(ParticipantStatus.INVITED);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MEETING_UPDATED), eq(meeting.getId()), eq(NOW), fields.capture());
        assertThat(fields.getValue()).containsEntry("meetingVersion", 4L)
                .containsEntry("changedFields", List.of("inviteeIds"))
                .containsEntry("inviteeIds", List.of(LAN, MINH))
                .containsEntry("addedInviteeIds", List.of())
                .containsEntry("removedInviteeIds", List.of(HA))
                .containsEntry("termsChanged", false)
                .containsEntry("updatedBy", null);
        verify(outbox, never()).append(eq(KafkaTopics.PARTICIPANT_LEFT), any(), any(), anyMap());
        verifyNoInteractions(lifecycle);
    }

    @Test
    void scheduledMeetingThatJustStartedPublishesNoUpdate() {
        Meeting meeting = meeting(MeetingStatus.SCHEDULED, LAN);
        when(meetings.touch(meeting.getId(), NOW, MeetingStatus.SCHEDULED)).thenReturn(0);

        service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.LEFT, HA));

        verify(outbox, never()).append(eq(KafkaTopics.MEETING_UPDATED), any(), any(), anyMap());
    }

    @Test
    void liveMeetingPublishesParticipantLeftEvenIfNotInRoom() {
        Meeting live = meeting(MeetingStatus.LIVE, LAN);
        participant(live, HA).setStatus(ParticipantStatus.JOINED);
        Meeting paused = meeting(MeetingStatus.PAUSED, LAN); // Hà chưa vào phòng.

        assertThat(service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.LEFT, HA))).isEqualTo(2);

        verify(outbox).append(KafkaTopics.PARTICIPANT_LEFT, live.getId(), NOW, Map.of("meetingId", live.getId(),
                "userId", HA, "reason", "REMOVED", "meetingStatus", "LIVE"));
        verify(outbox).append(KafkaTopics.PARTICIPANT_LEFT, paused.getId(), NOW, Map.of("meetingId", paused.getId(),
                "userId", HA, "reason", "REMOVED", "meetingStatus", "PAUSED"));
        verifyNoInteractions(lifecycle);
    }

    @Test
    void duplicateMessageChangesNothing() {
        Meeting meeting = meeting(MeetingStatus.LIVE, LAN);
        when(claimer.claim(any())).thenReturn(false);

        assertThat(service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.LEFT, HA))).isZero();

        assertThat(participant(meeting, HA).getStatus()).isEqualTo(ParticipantStatus.INVITED);
        verify(participants, never()).findOpenMeetingIdsOfMember(any(), any());
        verifyNoInteractions(outbox);
    }

    @Test
    void finishedMeetingAndRaceLostAreSkipped() {
        Meeting meeting = meeting(MeetingStatus.LIVE, LAN);
        // Cuộc họp vừa kết thúc giữa lúc tìm và lúc khóa.
        when(participants.findOpenMeetingIdsOfMember(TEAM, HA)).thenAnswer(call -> {
            meeting.setStatus(MeetingStatus.ENDED);
            return List.of(meeting.getId());
        });

        assertThat(service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.LEFT, HA))).isZero();

        assertThat(participant(meeting, HA).getStatus()).isEqualTo(ParticipantStatus.INVITED);
        verifyNoInteractions(outbox);
    }

    @Test
    void hostLeavingCancelsScheduledMeeting() {
        Meeting meeting = meeting(MeetingStatus.SCHEDULED, HA);

        assertThat(service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.REMOVED_BY_OWNER, LAN))).isEqualTo(1);

        assertThat(meeting.getStatus()).isEqualTo(MeetingStatus.CANCELLED);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> fields = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MEETING_CANCELLED), eq(meeting.getId()), eq(NOW), fields.capture());
        assertThat(fields.getValue()).containsEntry("cancelledBy", LAN)
                .containsEntry("reason", null)
                .containsEntry("hostId", HA)
                .containsEntry("meetingVersion", 4L)
                .containsEntry("inviteeIds", List.of(LAN, MINH));
        verify(outbox, never()).append(eq(KafkaTopics.PARTICIPANT_LEFT), any(), any(), anyMap());
        verifyNoInteractions(lifecycle);
    }

    @Test
    void hostLeavingEndsLiveMeetingAfterParticipantLeft() {
        Meeting meeting = meeting(MeetingStatus.LIVE, HA);

        service.memberRemoved(removed(HA, TeamMemberRemoved.Reason.LEFT, HA));

        assertThat(participant(meeting, HA).getStatus()).isEqualTo(ParticipantStatus.REMOVED);
        verify(outbox).append(eq(KafkaTopics.PARTICIPANT_LEFT), eq(meeting.getId()), eq(NOW), anyMap());
        verify(lifecycle).endMeeting(meeting.getId(), EndReason.HOST_REMOVED, NOW);
        verify(outbox, never()).append(eq(KafkaTopics.MEETING_CANCELLED), any(), any(), anyMap());
    }

    @Test
    void memberOutsideAnyMeetingIsNoop() {
        meeting(MeetingStatus.LIVE, LAN);

        assertThat(service.memberRemoved(removed(UUID.randomUUID(), TeamMemberRemoved.Reason.LEFT, LAN))).isZero();

        verify(outbox, never()).append(anyString(), any(), any(), anyMap());
    }

    private Meeting meeting(MeetingStatus status, UUID hostId) {
        Meeting meeting = new Meeting();
        meeting.setId(UUID.randomUUID());
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3");
        meeting.setHostId(hostId);
        meeting.setStatus(status);
        meeting.setScheduledStartAt(NOW.plusSeconds(3600));
        if (status != MeetingStatus.SCHEDULED) {
            meeting.setStartedAt(NOW.minusSeconds(600));
        }
        meeting.setCaptureMode(CaptureMode.PER_DEVICE);
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setVersion(3L);
        for (UUID userId : List.of(LAN, MINH, HA)) {
            String name = userId.equals(LAN) ? "Lan" : userId.equals(MINH) ? "Minh" : "Hà";
            meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), userId, name,
                    userId.equals(hostId) ? ParticipantRole.HOST : ParticipantRole.PARTICIPANT, true));
        }
        store.put(meeting.getId(), meeting);
        return meeting;
    }

    private static MeetingParticipant participant(Meeting meeting, UUID userId) {
        return meeting.getParticipants().stream().filter(p -> p.getUserId().equals(userId)).findFirst().orElseThrow();
    }

    private static TeamMemberRemoved removed(UUID userId, TeamMemberRemoved.Reason reason, UUID removedBy) {
        return new TeamMemberRemoved(UUID.randomUUID(), KafkaTopics.TEAM_MEMBER_REMOVED, NOW.minusSeconds(5), TEAM,
                "Nhóm đồ án MeetMate", userId, reason, removedBy, LAN);
    }
}
