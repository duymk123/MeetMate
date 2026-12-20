package vn.meetmate.notification.realtime;

import java.time.Instant;
import java.util.UUID;

/** Payload trên /topic/meetings/{meetingId}/focus (FocusLiveStatusMessage trong OpenAPI): chỉ có số (BR-FOCUS-03). */
public record FocusLiveStatusMessage(UUID meetingId, int distractedCount, int monitoredCount, Instant updatedAt) {

    /** Sự kiện nội bộ trong JVM: sequence dùng để bỏ message cũ, không gửi xuống desktop. */
    public record Changed(FocusLiveStatusMessage message, long sequence) {}
}
