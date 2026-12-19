package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesSource;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ProcessingFailureReason;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.Minutes;
import vn.meetmate.meeting.entity.MinutesVersion;
import vn.meetmate.meeting.messaging.InvalidEventException;
import vn.meetmate.meeting.messaging.ProcessedEventClaimer;
import vn.meetmate.meeting.messaging.event.ProcessingFailed;
import vn.meetmate.meeting.messaging.event.ProcessingProgressed;
import vn.meetmate.meeting.messaging.event.SummaryGenerated;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.repository.MinutesVersionRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** DUY-14 (UC-SUM-01): bản sao trạng thái job AI và biên bản DRAFT do AI tạo. */
class AiResultServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-12-15T04:03:20Z");
    private static final Instant ENDED = Instant.parse("2026-12-15T04:00:00Z");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID JOB = UUID.fromString("88888888-8888-4888-8888-888888888881");
    private static final UUID HOST = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private final ProcessedEventClaimer claimer = mock(ProcessedEventClaimer.class);
    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MinutesRepository minutes = mock(MinutesRepository.class);
    private final MinutesVersionRepository versions = mock(MinutesVersionRepository.class);
    private final AiResultServiceImpl service = new AiResultServiceImpl(claimer, meetings, minutes, versions,
            Clock.fixed(NOW, ZoneOffset.UTC));
    private Meeting meeting;

    @BeforeEach
    void setUp() {
        meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setStatus(MeetingStatus.ENDED);
        meeting.setEndedAt(ENDED);
        when(meetings.findById(MEETING)).thenAnswer(call -> Optional.of(meeting));
        when(claimer.claim(any())).thenReturn(true);
        when(meetings.updateProcessing(any(), any(), any(), anyInt(), any(), any())).thenReturn(1);
        when(minutes.findByMeetingIdForUpdate(MEETING)).thenReturn(Optional.empty());
        when(minutes.save(any(Minutes.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void progressedWritesStatusWithSequenceGuardAndClearsFailure() {
        assertThat(service.progressed(progressed(ProcessingStatus.SUMMARIZING, 2))).isTrue();
        verify(meetings).updateProcessing(MEETING, ProcessingStatus.SUMMARIZING, null, 2,
                Instant.parse("2026-12-15T04:01:30Z"), NOW);

        when(meetings.updateProcessing(any(), any(), any(), anyInt(), any(), any())).thenReturn(0);
        assertThat(service.progressed(progressed(ProcessingStatus.PENDING, 1))).isFalse();
    }

    @Test
    void progressedRejectsFailedStatusAndDuplicates() {
        assertThatThrownBy(() -> service.progressed(progressed(ProcessingStatus.FAILED, 4)))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> service.progressed(progressed(ProcessingStatus.NOT_STARTED, 4)))
                .isInstanceOf(InvalidEventException.class);

        when(claimer.claim(any())).thenReturn(false);
        assertThat(service.progressed(progressed(ProcessingStatus.COMPLETED, 5))).isFalse();
        verify(meetings, never()).updateProcessing(any(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void unknownOrUnfinishedMeetingIsAContractViolation() {
        when(meetings.findById(MEETING)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.progressed(progressed(ProcessingStatus.PENDING, 1)))
                .isInstanceOf(InvalidEventException.class);

        meeting.setStatus(MeetingStatus.LIVE);
        when(meetings.findById(MEETING)).thenReturn(Optional.of(meeting));
        assertThatThrownBy(() -> service.summaryGenerated(summary(1)))
                .isInstanceOf(InvalidEventException.class);
        verify(versions, never()).save(any());
    }

    @Test
    void insufficientContentFailsJobAndCreatesEmptyDraftOnce() {
        meeting.setMinutesRetentionDays(180);
        assertThat(service.failed(failed(ProcessingFailureReason.INSUFFICIENT_CONTENT))).isTrue();

        verify(meetings).updateProcessing(MEETING, ProcessingStatus.FAILED,
                ProcessingFailureReason.INSUFFICIENT_CONTENT, 3, Instant.parse("2026-12-15T04:06:00Z"), NOW);
        ArgumentCaptor<Minutes> saved = ArgumentCaptor.forClass(Minutes.class);
        verify(minutes).save(saved.capture());
        assertThat(saved.getValue().getMeetingId()).isEqualTo(MEETING);
        assertThat(saved.getValue().getStatus()).isEqualTo(MinutesStatus.DRAFT);
        assertThat(saved.getValue().getLatestVersionNumber()).isZero();
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(Instant.parse("2027-06-13T04:00:00Z"));
        verify(versions, never()).save(any());

        when(minutes.findByMeetingIdForUpdate(MEETING)).thenReturn(Optional.of(saved.getValue()));
        service.failed(failed(ProcessingFailureReason.INSUFFICIENT_CONTENT));
        verify(minutes).save(any(Minutes.class));
    }

    @Test
    void otherFailuresKeepMinutesAsTheyAre() {
        service.failed(failed(ProcessingFailureReason.EXTRACTION_FAILED));
        service.failed(failed(ProcessingFailureReason.LLM_UNAVAILABLE));
        verify(minutes, never()).save(any());
        verify(meetings).updateProcessing(eq(MEETING), eq(ProcessingStatus.FAILED),
                eq(ProcessingFailureReason.EXTRACTION_FAILED), eq(3), any(), eq(NOW));
    }

    @Test
    void firstSummaryCreatesDraftWithAiVersionOne() {
        assertThat(service.summaryGenerated(summary(1))).isTrue();

        ArgumentCaptor<Minutes> created = ArgumentCaptor.forClass(Minutes.class);
        verify(minutes).save(created.capture());
        assertThat(created.getValue().getStatus()).isEqualTo(MinutesStatus.DRAFT);
        assertThat(created.getValue().getExpiresAt()).isNull();
        assertThat(created.getValue().getLatestVersionNumber()).isEqualTo(1);
        MinutesVersion version = savedVersion();
        assertThat(version.getMinutesId()).isEqualTo(created.getValue().getId());
        assertThat(version.getVersionNumber()).isEqualTo(1);
        assertThat(version.getSource()).isEqualTo(MinutesSource.AI);
        assertThat(version.getCreatedBy()).isNull();
        assertThat(version.getAiGeneration()).isEqualTo(1);
        assertThat(version.getAiJobId()).isEqualTo(JOB);
        assertThat(version.getAiPromptVersion()).isEqualTo("summary-v1");
        assertThat(version.getContent().overview()).isEqualTo("Tổng quan");
        assertThat(version.getCreatedAt()).isEqualTo(NOW);
        // summary.generated không mang sequence nên không đổi trạng thái job.
        verify(meetings, never()).updateProcessing(any(), any(), any(), anyInt(), any(), any());
    }

    @Test
    void regenerationAddsVersionAndKeepsPublishedStatus() {
        Minutes published = new Minutes(UUID.randomUUID(), MEETING, null);
        published.setStatus(MinutesStatus.PUBLISHED);
        published.setLatestVersionNumber(3);
        published.setPublishedVersionNumber(3);
        when(minutes.findByMeetingIdForUpdate(MEETING)).thenReturn(Optional.of(published));

        assertThat(service.summaryGenerated(summary(2))).isTrue();

        assertThat(savedVersion().getVersionNumber()).isEqualTo(4);
        assertThat(published.getLatestVersionNumber()).isEqualTo(4);
        assertThat(published.getStatus()).isEqualTo(MinutesStatus.PUBLISHED);
        assertThat(published.getPublishedVersionNumber()).isEqualTo(3);
        verify(minutes, never()).save(any());
    }

    @Test
    void sameGenerationIsNotAddedTwice() {
        Minutes draft = new Minutes(UUID.randomUUID(), MEETING, null);
        draft.setLatestVersionNumber(1);
        when(minutes.findByMeetingIdForUpdate(MEETING)).thenReturn(Optional.of(draft));
        when(versions.existsByMinutesIdAndAiGeneration(draft.getId(), 1)).thenReturn(true);

        assertThat(service.summaryGenerated(summary(1))).isFalse();
        verify(versions, never()).save(any());
        assertThat(draft.getLatestVersionNumber()).isEqualTo(1);
    }

    private MinutesVersion savedVersion() {
        ArgumentCaptor<MinutesVersion> version = ArgumentCaptor.forClass(MinutesVersion.class);
        verify(versions).save(version.capture());
        return version.getValue();
    }

    private static ProcessingProgressed progressed(ProcessingStatus status, int sequence) {
        return new ProcessingProgressed(UUID.randomUUID(), "processing.progressed",
                Instant.parse("2026-12-15T04:01:30Z"), MEETING, JOB, status, sequence, 0);
    }

    private static ProcessingFailed failed(ProcessingFailureReason reason) {
        return new ProcessingFailed(UUID.randomUUID(), "processing.failed", Instant.parse("2026-12-15T04:06:00Z"),
                MEETING, JOB, HOST, ProcessingFailed.Stage.SUMMARIZING, reason, 3, 3, true);
    }

    private static SummaryGenerated summary(int generation) {
        MinutesContent content = new MinutesContent("Tổng quan", List.of(), List.of(), List.of());
        return new SummaryGenerated(UUID.randomUUID(), "summary.generated", Instant.parse("2026-12-15T04:03:10Z"),
                MEETING, JOB, HOST, generation, LlmMode.EXTERNAL_API, "summary-v1", content, 0);
    }
}
