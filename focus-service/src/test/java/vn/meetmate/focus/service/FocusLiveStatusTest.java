package vn.meetmate.focus.service;

import org.junit.jupiter.api.Test;
import vn.meetmate.focus.common.MeetingStatus;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.messaging.OutboxWriter;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.service.FocusLiveStatus.Counts;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Điều kiện phát focus.live-status (docs/kafka/events.md). Các trường hợp qua API nằm ở FocusSessionApiTest. */
class FocusLiveStatusTest {
    private static final Instant NOW = Instant.parse("2026-12-15T03:35:00Z");

    private final FocusWarningRepository warnings = mock(FocusWarningRepository.class);
    private final OutboxWriter outbox = mock(OutboxWriter.class);
    private final FocusLiveStatus live = new FocusLiveStatus(mock(FocusSessionRepository.class), warnings, outbox);

    @Test
    void changedCountsArePublishedOnlyUntilTheMeetingEnds() {
        MeetingFocusPolicy policy = new MeetingFocusPolicy();
        policy.setMeetingId(UUID.randomUUID());
        policy.setHostId(UUID.randomUUID());
        policy.setLiveSequence(6);
        when(warnings.countDistracted(policy.getMeetingId())).thenReturn(1L);

        policy.setMeetingStatus(MeetingStatus.ENDED);
        live.publishIfChanged(policy, new Counts(0, 0), NOW);
        verifyNoInteractions(outbox);
        assertThat(policy.getLiveSequence()).isEqualTo(6);

        policy.setMeetingStatus(MeetingStatus.PAUSED);
        live.publishIfChanged(policy, new Counts(0, 0), NOW);
        verify(outbox).append(KafkaTopics.FOCUS_LIVE_STATUS, policy.getMeetingId(), NOW,
                Map.of("meetingId", policy.getMeetingId(), "hostId", policy.getHostId(), "distractedCount", 1L,
                        "monitoredCount", 0L, "sequence", 7));
    }
}
