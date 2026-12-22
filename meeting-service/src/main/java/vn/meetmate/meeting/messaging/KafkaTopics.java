package vn.meetmate.meeting.messaging;

import java.util.List;

/**
 * Tên topic Kafka của MeetMate (docs/kafka/events.md). Tên topic cũng là eventType trong envelope.
 * Topic do infrastructure/kafka/init-topics.sh tạo; broker tắt tự tạo topic.
 */
public final class KafkaTopics {
    public static final String USER_REGISTERED = "user.registered";
    public static final String TEAM_MEMBER_INVITED = "team.member-invited";
    public static final String TEAM_MEMBER_JOINED = "team.member-joined";
    public static final String TEAM_MEMBER_REMOVED = "team.member-removed";
    public static final String MEETING_SCHEDULED = "meeting.scheduled";
    public static final String MEETING_UPDATED = "meeting.updated";
    public static final String MEETING_CANCELLED = "meeting.cancelled";
    public static final String MEETING_STARTED = "meeting.started";
    public static final String MEETING_PAUSED = "meeting.paused";
    public static final String MEETING_RESUMED = "meeting.resumed";
    public static final String MEETING_ENDED = "meeting.ended";
    public static final String PARTICIPANT_JOINED = "participant.joined";
    public static final String PARTICIPANT_LEFT = "participant.left";
    public static final String PARTICIPANT_MEDIA_CHANGED = "participant.media-changed";
    public static final String MINUTES_PUBLISHED = "minutes.published";
    public static final String TRANSCRIPT_SEGMENT_FINALIZED = "transcript.segment-finalized";
    public static final String PROCESSING_PROGRESSED = "processing.progressed";
    public static final String SUMMARY_GENERATED = "summary.generated";
    public static final String ACTIONITEMS_EXTRACTED = "actionitems.extracted";
    public static final String PROCESSING_FAILED = "processing.failed";
    public static final String TASKS_SUGGESTED = "tasks.suggested";
    public static final String TASKS_UNASSIGNED = "tasks.unassigned";
    public static final String TASK_ASSIGNED = "task.assigned";
    public static final String TASK_STATUS_CHANGED = "task.status-changed";
    public static final String TASK_DUE_SOON = "task.due-soon";
    public static final String TASK_OVERDUE = "task.overdue";
    public static final String FOCUS_LIVE_STATUS = "focus.live-status";
    public static final String FOCUS_REPORT_READY = "focus.report-ready";
    public static final String FOCUS_WARNING_DISPUTED = "focus.warning-disputed";
    public static final String FOCUS_DISPUTE_RESOLVED = "focus.dispute-resolved";

    /** DLQ của meeting-service. */
    public static final String DLQ = "meeting.dlq";

    /** Topic meeting-service phát qua outbox. */
    public static final List<String> PRODUCED = List.of(
            MEETING_SCHEDULED,
            MEETING_UPDATED,
            MEETING_CANCELLED,
            MEETING_STARTED,
            MEETING_PAUSED,
            MEETING_RESUMED,
            MEETING_ENDED,
            PARTICIPANT_JOINED,
            PARTICIPANT_LEFT,
            PARTICIPANT_MEDIA_CHANGED,
            MINUTES_PUBLISHED);

    /** Topic meeting-service nghe (consumer group meetmate-meeting). */
    public static final List<String> CONSUMED = List.of(
            TEAM_MEMBER_REMOVED,
            PROCESSING_PROGRESSED,
            SUMMARY_GENERATED,
            PROCESSING_FAILED);

    private KafkaTopics() {
    }
}
