package vn.meetmate.meeting.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Body POST /meetings/{id}/minutes/publish: phiên bản chủ trì đang xem (UC-SUM-05). */
public record PublishMinutesRequest(@NotNull @Positive Integer versionNumber) {
}
