package vn.meetmate.notification.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * meeting.started (docs/kafka/events.md), key meetingId. Chỉ khai báo trường notification-service dùng: hủy lời nhắc
 * (MINH-17), đẩy trạng thái LIVE và MEETING_STARTED cho người chưa vào phòng (MINH-18).
 */
public record MeetingStarted(@NotNull UUID messageId,
                             @NotBlank String eventType,
                             @NotNull Instant occurredAt,
                             @NotNull UUID meetingId,
                             @NotNull @Positive Long meetingVersion,
                             @NotNull UUID teamId,
                             @NotBlank String title,
                             @NotNull UUID hostId,
                             @NotBlank String timezone,
                             @NotNull Instant startedAt,
                             @NotNull Instant autoEndAt,
                             @NotEmpty List<@NotNull @Valid Participant> participants) implements BusinessEvent {

    /** Phần tử participants[] dùng chung của meeting.started, meeting.ended. */
    public record Participant(@NotNull UUID userId,
                              @NotBlank String displayName,
                              @NotBlank String role,
                              @NotBlank String status) {
        /** "Chưa vào phòng" (UC-MEET-06 bước 5): chưa từng vào hoặc đã rời trước khi bắt đầu. */
        public boolean notInRoom() {
            return "INVITED".equals(status) || "LEFT".equals(status);
        }
    }

    @Override
    public UUID key() {
        return meetingId;
    }
}
