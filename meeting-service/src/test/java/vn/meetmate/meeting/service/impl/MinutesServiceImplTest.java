package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesSource;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.common.ProcessingFailureReason;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.dto.response.MinutesVersionSummaryResponse;
import vn.meetmate.meeting.dto.response.MinutesViewResponse;
import vn.meetmate.meeting.dto.response.ProcessingStateResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.Minutes;
import vn.meetmate.meeting.entity.MinutesVersion;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.repository.MinutesVersionRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-15, DUY-16, DUY-17: xem, sửa, mở lại biên bản và tạo lại tóm tắt. */
class MinutesServiceImplTest {
    private static final Instant ENDED = Instant.parse("2026-12-15T04:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-16T09:00:00Z");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID TUAN = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Actor HOST = new Actor(LAN, BusinessRole.USER, null);
    private static final Actor MINH_ACTOR = new Actor(MINH, BusinessRole.USER, null);
    private static final Actor TEAMMATE = new Actor(TUAN, BusinessRole.USER, null);

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MinutesRepository minutesRepository = mock(MinutesRepository.class);
    private final MinutesVersionRepository versionRepository = mock(MinutesVersionRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final AiClient aiClient = mock(AiClient.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final List<MinutesVersion> stored = new ArrayList<>();
    private MinutesServiceImpl service;
    private Meeting meeting;
    private Minutes minutes;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new MinutesServiceImpl(meetings, minutesRepository, versionRepository, teamClient, aiClient, outbox,
                Clock.fixed(NOW, ZoneOffset.UTC), transactions);
        meeting = endedMeeting();
        minutes = new Minutes(UUID.randomUUID(), MEETING, null);
        when(meetings.findById(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(meetings.findByIdForUpdate(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(minutesRepository.findByMeetingId(MEETING)).thenAnswer(call -> Optional.ofNullable(minutes));
        when(minutesRepository.findByMeetingIdForUpdate(MEETING)).thenAnswer(call -> Optional.ofNullable(minutes));
        when(versionRepository.save(any(MinutesVersion.class))).thenAnswer(call -> {
            stored.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(versionRepository.findByMinutesIdAndVersionNumber(any(), anyInt())).thenAnswer(call -> stored.stream()
                .filter(v -> v.getVersionNumber() == (int) call.getArgument(1)).findFirst());
        when(versionRepository.findByMinutesIdOrderByVersionNumberDesc(any())).thenAnswer(call -> stored.stream()
                .sorted(Comparator.comparingInt(MinutesVersion::getVersionNumber).reversed()).toList());
    }

    // UC-SUM-02 xem biên bản

    @Test
    void invitedSeesLatestVersionWithAiLabel() {
        addAiVersion(1);
        addHostVersion(2);
        addAiVersion(3);
        publish(2);

        MinutesViewResponse view = service.view(MINH_ACTOR, MEETING);

        assertThat(view.status()).isEqualTo(MinutesStatus.PUBLISHED);
        assertThat(view.latestVersionNumber()).isEqualTo(3);
        assertThat(view.minutes().versionNumber()).isEqualTo(3);
        assertThat(view.minutes().aiGenerated()).isTrue();
        assertThat(view.minutes().published()).isFalse();
        assertThat(view.minutes().createdBy()).isNull();
        assertThat(view.minutes().content().overview()).isEqualTo("Bản 3");
        assertThat(view.minutes().content().actionItemIds()).isEmpty();
        assertThat(view.publishedVersionNumber()).isEqualTo(2);
        assertThat(view.publishedBy().displayName()).isEqualTo("Lan");
        assertThat(view.canEdit()).isFalse();
        assertThat(view.regenerateRemaining()).isEqualTo(5);
        assertThat(view.transcriptAvailable()).isTrue();
        assertThat(view.processing().status()).isEqualTo(ProcessingStatus.COMPLETED);
        verifyNoInteractions(teamClient);
    }

    @Test
    void teammateSeesOnlyPublishedVersionAfterTeamCheck() {
        addAiVersion(1);
        addHostVersion(2);
        addAiVersion(3);
        publish(2);
        minutes.setStatus(MinutesStatus.DRAFT);

        MinutesViewResponse view = service.view(TEAMMATE, MEETING);

        verify(teamClient).getMember(TEAM, TUAN);
        assertThat(view.minutes().versionNumber()).isEqualTo(2);
        assertThat(view.minutes().source()).isEqualTo(MinutesSource.HOST);
        assertThat(view.minutes().createdBy().displayName()).isEqualTo("Lan");
        assertThat(view.minutes().aiGenerated()).isFalse();
        assertThat(view.minutes().published()).isTrue();
        assertThat(view.latestVersionNumber()).isNull();
        assertThat(view.canEdit()).isFalse();
    }

    @Test
    void teammateWithoutPublishedVersionOrOutsideTeamGetsNotFound() {
        addAiVersion(1);
        assertCode(() -> service.view(TEAMMATE, MEETING), ErrorCode.NOT_FOUND);
        verifyNoInteractions(teamClient);

        publish(1);
        when(teamClient.getMember(TEAM, TUAN)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Team not found"));
        assertCode(() -> service.view(TEAMMATE, MEETING), ErrorCode.NOT_FOUND);

        participant(HA).setStatus(ParticipantStatus.REMOVED);
        when(teamClient.getMember(TEAM, HA)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "Team not found"));
        assertCode(() -> service.versions(new Actor(HA, BusinessRole.USER, null), MEETING), ErrorCode.NOT_FOUND);
    }

    @Test
    void noMinutesYetShowsProcessingState() {
        minutes = null;
        meeting.setProcessingStatus(ProcessingStatus.FAILED);
        meeting.setProcessingFailureReason(ProcessingFailureReason.LLM_UNAVAILABLE);
        meeting.setProcessingUpdatedAt(ENDED.plusSeconds(360));

        MinutesViewResponse view = service.view(HOST, MEETING);

        assertThat(view.status()).isNull();
        assertThat(view.minutes()).isNull();
        assertThat(view.canEdit()).isFalse();
        assertThat(view.processing().failureReason()).isEqualTo(ProcessingFailureReason.LLM_UNAVAILABLE);
        assertThat(view.processing().updatedAt()).isEqualTo(ENDED.plusSeconds(360));
        assertCode(() -> service.view(TEAMMATE, MEETING), ErrorCode.NOT_FOUND);
    }

    @Test
    void emptyDraftLetsHostWriteFromScratch() {
        MinutesViewResponse view = service.view(HOST, MEETING);

        assertThat(view.status()).isEqualTo(MinutesStatus.DRAFT);
        assertThat(view.minutes()).isNull();
        assertThat(view.latestVersionNumber()).isNull();
        assertThat(view.canEdit()).isTrue();
        assertThat(service.view(MINH_ACTOR, MEETING).canEdit()).isFalse();
    }

    @Test
    void purgedMinutesAreGoneAndOldTranscriptIsFlagged() {
        addAiVersion(1);
        minutes.setPurgedAt(NOW);
        assertCode(() -> service.view(MINH_ACTOR, MEETING), ErrorCode.MINUTES_EXPIRED);

        minutes.setPurgedAt(null);
        meeting.setTranscriptRetentionDays(30);
        meeting.setEndedAt(NOW.minusSeconds(30L * 24 * 3600));
        assertThat(service.view(MINH_ACTOR, MEETING).transcriptAvailable()).isFalse();
    }

    @Test
    void versionHistoryIsNewestFirstForInvitedOnly() {
        addAiVersion(1);
        addHostVersion(2);
        publish(1);

        List<MinutesVersionSummaryResponse> list = service.versions(MINH_ACTOR, MEETING);

        assertThat(list).extracting(MinutesVersionSummaryResponse::versionNumber).containsExactly(2, 1);
        assertThat(list).extracting(MinutesVersionSummaryResponse::published).containsExactly(false, true);
        assertThat(list.get(0).createdBy().userId()).isEqualTo(LAN);
        assertThat(service.version(MINH_ACTOR, MEETING, 1).content().overview()).isEqualTo("Bản 1");
        assertCode(() -> service.version(MINH_ACTOR, MEETING, 9), ErrorCode.NOT_FOUND);
        assertCode(() -> service.versions(TEAMMATE, MEETING), ErrorCode.NOT_FOUND);
        assertCode(() -> service.version(TEAMMATE, MEETING, 1), ErrorCode.NOT_FOUND);
    }

    // UC-SUM-03 sửa biên bản

    @Test
    void hostSavesNewHostVersionOnLatest() {
        addAiVersion(1);

        MinutesViewResponse view = service.save(HOST, MEETING, 1, content("Chủ trì sửa"));

        assertThat(minutes.getLatestVersionNumber()).isEqualTo(2);
        MinutesVersion saved = stored.get(1);
        assertThat(saved.getVersionNumber()).isEqualTo(2);
        assertThat(saved.getSource()).isEqualTo(MinutesSource.HOST);
        assertThat(saved.getCreatedBy()).isEqualTo(LAN);
        assertThat(saved.getAiGeneration()).isNull();
        assertThat(saved.getCreatedAt()).isEqualTo(NOW);
        assertThat(view.minutes().versionNumber()).isEqualTo(2);
        assertThat(view.minutes().aiGenerated()).isFalse();
        assertThat(view.latestVersionNumber()).isEqualTo(2);
        assertThat(view.canEdit()).isTrue();
        verify(minutesRepository).saveAndFlush(minutes);
    }

    @Test
    void firstSaveOfEmptyMinutesUsesNullBase() {
        service.save(HOST, MEETING, null, content("Viết từ đầu"));
        assertThat(stored).singleElement().satisfies(v -> assertThat(v.getVersionNumber()).isEqualTo(1));

        assertCode(() -> service.save(HOST, MEETING, null, content("Lần hai")), ErrorCode.CONCURRENT_UPDATE);
    }

    @Test
    void staleBaseIsConcurrentUpdate() {
        addAiVersion(1);
        addAiVersion(2);

        assertCode(() -> service.save(HOST, MEETING, 1, content("Cũ")), ErrorCode.CONCURRENT_UPDATE);
        assertThat(stored).hasSize(2);
    }

    @Test
    void onlyHostSavesDraftMinutes() {
        addAiVersion(1);
        assertCode(() -> service.save(MINH_ACTOR, MEETING, 1, content("x")), ErrorCode.FORBIDDEN);
        assertCode(() -> service.save(TEAMMATE, MEETING, 1, content("x")), ErrorCode.NOT_FOUND);

        publish(1);
        assertThatThrownBy(() -> service.save(HOST, MEETING, 1, content("x")))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
                    assertThat(e.getExtra()).isEqualTo(Map.of("currentStatus", "PUBLISHED"));
                });

        minutes = null;
        assertCode(() -> service.save(HOST, MEETING, null, content("x")), ErrorCode.INVALID_STATE);
        verify(versionRepository, never()).save(any());
    }

    @Test
    void reopenMovesPublishedBackToDraftAndKeepsPublishedVersion() {
        addAiVersion(1);
        publish(1);

        MinutesViewResponse view = service.reopen(HOST, MEETING);

        assertThat(minutes.getStatus()).isEqualTo(MinutesStatus.DRAFT);
        assertThat(minutes.getPublishedVersionNumber()).isEqualTo(1);
        assertThat(view.canEdit()).isTrue();
        assertThat(view.publishedVersionNumber()).isEqualTo(1);

        assertCode(() -> service.reopen(HOST, MEETING), ErrorCode.INVALID_STATE);
        assertCode(() -> service.reopen(MINH_ACTOR, MEETING), ErrorCode.FORBIDDEN);
    }


    // UC-SUM-05 phát hành biên bản

    @Test
    @SuppressWarnings("unchecked")
    void publishMarksLatestVersionAndEmitsEvent() {
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTitle("Họp sprint 3");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        addAiVersion(1);
        stored.set(0, MinutesVersion.fromAi(minutes.getId(), 1, new MinutesContent("Tổng quan", List.of(),
                List.of(new MinutesContent.Item("Demo thứ Sáu", List.of(UUID.randomUUID()))), List.of()),
                1, UUID.randomUUID(), "summary-v1", ENDED));

        MinutesViewResponse view = service.publish(HOST, MEETING, 1);

        assertThat(minutes.getStatus()).isEqualTo(MinutesStatus.PUBLISHED);
        assertThat(minutes.getPublishedVersionNumber()).isEqualTo(1);
        assertThat(minutes.getPublishedAt()).isEqualTo(NOW);
        assertThat(minutes.getPublishedBy()).isEqualTo(LAN);
        assertThat(view.canEdit()).isFalse();
        assertThat(view.minutes().published()).isTrue();
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MINUTES_PUBLISHED), eq(MEETING), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("teamId", TEAM).containsEntry("teamName", "Nhóm đồ án MeetMate")
                .containsEntry("title", "Họp sprint 3").containsEntry("timezone", "Asia/Ho_Chi_Minh")
                .containsEntry("startedAt", ENDED.minusSeconds(3600)).containsEntry("versionNumber", 1)
                .containsEntry("republished", false).containsEntry("publishedBy", LAN)
                .containsEntry("overview", "Tổng quan").containsEntry("decisions", List.of("Demo thứ Sáu"))
                .containsEntry("aiGenerated", true);
    }

    @Test
    @SuppressWarnings("unchecked")
    void republishAfterReopenIsFlagged() {
        addAiVersion(1);
        publish(1);
        minutes.setStatus(MinutesStatus.DRAFT);
        addHostVersion(2);

        service.publish(HOST, MEETING, 2);

        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(outbox).append(eq(KafkaTopics.MINUTES_PUBLISHED), eq(MEETING), eq(NOW), payload.capture());
        assertThat(payload.getValue()).containsEntry("republished", true).containsEntry("versionNumber", 2)
                .containsEntry("aiGenerated", false);
        assertThat(minutes.getPublishedVersionNumber()).isEqualTo(2);
    }

    @Test
    void publishRejectsWrongStateStaleVersionAndEmptyMinutes() {
        assertCode(() -> service.publish(HOST, MEETING, 1), ErrorCode.MINUTES_EMPTY);

        addAiVersion(1);
        assertCode(() -> service.publish(MINH_ACTOR, MEETING, 1), ErrorCode.FORBIDDEN);
        assertCode(() -> service.publish(HOST, MEETING, 2), ErrorCode.CONCURRENT_UPDATE);

        addHostVersion(2);
        stored.set(1, MinutesVersion.fromHost(minutes.getId(), 2, content(" "), LAN, NOW));
        assertCode(() -> service.publish(HOST, MEETING, 2), ErrorCode.MINUTES_EMPTY);

        publish(1);
        assertCode(() -> service.publish(HOST, MEETING, 2), ErrorCode.INVALID_STATE);
        verifyNoInteractions(outbox);
    }

    // UC-SUM-04 tạo lại tóm tắt

    @Test
    void regenerateCallsAiAndCountsTowardsLimit() {
        meeting.setReprocessCount(2);
        meeting.setProcessingFailureReason(null);
        when(aiClient.reprocess(MEETING, LAN, true)).thenReturn(new AiClient.ProcessingJob(MEETING,
                ProcessingStatus.PENDING, 3, Instant.parse("2026-12-16T09:00:01Z")));

        ProcessingStateResponse state = service.regenerate(HOST, MEETING, true);

        assertThat(state.status()).isEqualTo(ProcessingStatus.PENDING);
        assertThat(state.failureReason()).isNull();
        assertThat(state.updatedAt()).isEqualTo(Instant.parse("2026-12-16T09:00:01Z"));
        assertThat(meeting.getReprocessCount()).isEqualTo(3);
        assertThat(meeting.getProcessingSequence()).isEqualTo(5);
        verify(meetings).saveAndFlush(meeting);
    }

    @Test
    void regenerateAfterFailureClearsReason() {
        meeting.setProcessingStatus(ProcessingStatus.FAILED);
        meeting.setProcessingFailureReason(ProcessingFailureReason.LLM_UNAVAILABLE);
        when(aiClient.reprocess(MEETING, LAN, false)).thenReturn(new AiClient.ProcessingJob(MEETING,
                ProcessingStatus.PENDING, 1, NOW));

        service.regenerate(HOST, MEETING, false);

        assertThat(meeting.getProcessingStatus()).isEqualTo(ProcessingStatus.PENDING);
        assertThat(meeting.getProcessingFailureReason()).isNull();
    }

    @Test
    void regenerateChecksInDocumentedOrder() {
        assertCode(() -> service.regenerate(MINH_ACTOR, MEETING, false), ErrorCode.FORBIDDEN);

        meeting.setReprocessCount(5);
        meeting.setProcessingStatus(ProcessingStatus.SUMMARIZING);
        assertCode(() -> service.regenerate(HOST, MEETING, false), ErrorCode.REPROCESS_LIMIT_REACHED);

        meeting.setReprocessCount(4);
        assertCode(() -> service.regenerate(HOST, MEETING, false), ErrorCode.PROCESSING_IN_PROGRESS);
        meeting.setProcessingStatus(ProcessingStatus.NOT_STARTED);
        assertCode(() -> service.regenerate(HOST, MEETING, false), ErrorCode.PROCESSING_IN_PROGRESS);

        meeting.setProcessingStatus(ProcessingStatus.COMPLETED);
        meeting.setEndedAt(NOW.minusSeconds(91L * 24 * 3600));
        assertCode(() -> service.regenerate(HOST, MEETING, false), ErrorCode.TRANSCRIPT_EXPIRED);

        meeting.setStatus(MeetingStatus.LIVE);
        assertCode(() -> service.regenerate(HOST, MEETING, false), ErrorCode.INVALID_STATE);
        verifyNoInteractions(aiClient);
    }

    @Test
    void aiFailureDoesNotCount() {
        when(aiClient.reprocess(any(), any(), anyBoolean()))
                .thenThrow(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE, "AI service unavailable"));

        assertCode(() -> service.regenerate(HOST, MEETING, false), ErrorCode.AI_SERVICE_UNAVAILABLE);
        assertThat(meeting.getReprocessCount()).isZero();
        assertThat(meeting.getProcessingStatus()).isEqualTo(ProcessingStatus.COMPLETED);
        verify(meetings, never()).saveAndFlush(any());
    }

    private void addAiVersion(int number) {
        stored.add(MinutesVersion.fromAi(minutes.getId(), number, content("Bản " + number), number,
                UUID.randomUUID(), "summary-v1", ENDED.plusSeconds(number)));
        minutes.setLatestVersionNumber(number);
    }

    private void addHostVersion(int number) {
        stored.add(MinutesVersion.fromHost(minutes.getId(), number, content("Bản " + number), LAN,
                ENDED.plusSeconds(number)));
        minutes.setLatestVersionNumber(number);
    }

    private void publish(int number) {
        minutes.setStatus(MinutesStatus.PUBLISHED);
        minutes.setPublishedVersionNumber(number);
        minutes.setPublishedAt(ENDED.plusSeconds(600));
        minutes.setPublishedBy(LAN);
    }

    private static MinutesContent content(String overview) {
        return new MinutesContent(overview, List.of(), List.of(), List.of());
    }

    private MeetingParticipant participant(UUID userId) {
        return meeting.getParticipants().stream().filter(p -> p.getUserId().equals(userId)).findFirst().orElseThrow();
    }

    private static void assertCode(Runnable call, ErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private static Meeting endedMeeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setHostId(LAN);
        meeting.setStatus(MeetingStatus.ENDED);
        meeting.setStartedAt(ENDED.minusSeconds(3600));
        meeting.setEndedAt(ENDED);
        meeting.setTranscriptRetentionDays(90);
        meeting.setProcessingStatus(ProcessingStatus.COMPLETED);
        meeting.setProcessingSequence(5);
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true));
        return meeting;
    }
}
