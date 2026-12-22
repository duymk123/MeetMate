package vn.meetmate.notification.realtime;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.UUID;

/**
 * MeetingStateMessage trên /topic/meetings/{id}/state (notification-service-openapi.yaml). Là "gợi ý làm mới": desktop
 * mất message hoặc nhận lệch thứ tự giữa các topic thì gọi REST để lấy trạng thái đúng. Trường không dùng bỏ khỏi JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MeetingStateMessage(UUID meetingId,
                                  String kind,
                                  String status,
                                  Integer termsVersion,
                                  UUID userId,
                                  String processingStatus,
                                  String minutesStatus,
                                  Instant autoEndAt,
                                  Long offsetMs,
                                  Instant occurredAt) {
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    public static final String POLICY_UPDATED = "POLICY_UPDATED";
    public static final String PARTICIPANT_JOINED = "PARTICIPANT_JOINED";
    public static final String PARTICIPANT_LEFT = "PARTICIPANT_LEFT";
    public static final String PARTICIPANT_MEDIA_CHANGED = "PARTICIPANT_MEDIA_CHANGED";
    public static final String PROCESSING_CHANGED = "PROCESSING_CHANGED";

    public static MeetingStateMessage status(UUID meetingId, String status, Instant autoEndAt, Long offsetMs,
                                             Instant occurredAt) {
        return new MeetingStateMessage(meetingId, STATUS_CHANGED, status, null, null, null, null, autoEndAt, offsetMs,
                occurredAt);
    }

    public static MeetingStateMessage policy(UUID meetingId, int termsVersion, Instant occurredAt) {
        return new MeetingStateMessage(meetingId, POLICY_UPDATED, null, termsVersion, null, null, null, null, null,
                occurredAt);
    }

    /** Trạng thái xử lý sau họp: PENDING đến COMPLETED từ processing.progressed, FAILED từ processing.failed. */
    public static MeetingStateMessage processing(UUID meetingId, String processingStatus, Instant occurredAt) {
        return new MeetingStateMessage(meetingId, PROCESSING_CHANGED, null, null, null, processingStatus, null, null,
                null, occurredAt);
    }

    /** status là trạng thái cuộc họp lúc người đó vào, rời hoặc đổi mic, camera. */
    public static MeetingStateMessage participant(UUID meetingId, String kind, UUID userId, String meetingStatus,
                                                  Instant occurredAt) {
        return new MeetingStateMessage(meetingId, kind, meetingStatus, null, userId, null, null, null, null,
                occurredAt);
    }
}
