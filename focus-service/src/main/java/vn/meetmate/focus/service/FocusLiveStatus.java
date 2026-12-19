package vn.meetmate.focus.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.MeetingStatus;
import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.messaging.OutboxWriter;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ghi outbox focus.live-status khi số người mất tập trung hoặc số người đang được giám sát đổi (docs/kafka/events.md).
 * Message chỉ có hai con số, không có ai là ai (BR-FOCUS-03). Bên gọi đã khóa dòng meeting_focus_policies, đếm bằng
 * {@link #counts} trước khi đổi dữ liệu rồi gọi {@link #publishIfChanged} trong cùng transaction.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class FocusLiveStatus {
    private final FocusSessionRepository sessions;
    private final FocusWarningRepository warnings;
    private final OutboxWriter outbox;

    /** distracted: người có ít nhất một cảnh báo mở. monitored: người có phiên ACTIVE. */
    public record Counts(long distracted, long monitored) {
    }

    public FocusLiveStatus(FocusSessionRepository sessions, FocusWarningRepository warnings, OutboxWriter outbox) {
        this.sessions = sessions;
        this.warnings = warnings;
        this.outbox = outbox;
    }

    public Counts counts(UUID meetingId) {
        return new Counts(warnings.countDistracted(meetingId),
                sessions.countByMeetingIdAndStatus(meetingId, SessionStatus.ACTIVE));
    }

    /** Không phát khi hai con số giữ nguyên, và không phát sau khi cuộc họp kết thúc. */
    public void publishIfChanged(MeetingFocusPolicy policy, Counts before, Instant now) {
        Counts after = counts(policy.getMeetingId());
        if (policy.getMeetingStatus() == MeetingStatus.ENDED || after.equals(before)) {
            return;
        }
        policy.setLiveSequence(policy.getLiveSequence() + 1);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", policy.getMeetingId());
        fields.put("hostId", policy.getHostId());
        fields.put("distractedCount", after.distracted());
        fields.put("monitoredCount", after.monitored());
        fields.put("sequence", policy.getLiveSequence());
        outbox.append(KafkaTopics.FOCUS_LIVE_STATUS, policy.getMeetingId(), now, fields);
    }
}
