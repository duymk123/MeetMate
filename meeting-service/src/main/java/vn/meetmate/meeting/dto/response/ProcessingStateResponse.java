package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.ProcessingFailureReason;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.entity.Meeting;

import java.time.Instant;

/** ProcessingState: bản sao trạng thái job AI lưu ở meetings.processing_*. */
public record ProcessingStateResponse(ProcessingStatus status,
                                      ProcessingFailureReason failureReason,
                                      Instant updatedAt) {

    public static ProcessingStateResponse of(Meeting meeting) {
        return new ProcessingStateResponse(meeting.getProcessingStatus(), meeting.getProcessingFailureReason(),
                meeting.getProcessingUpdatedAt());
    }
}
