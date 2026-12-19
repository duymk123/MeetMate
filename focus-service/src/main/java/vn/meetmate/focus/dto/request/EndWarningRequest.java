package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** Body của PATCH /focus/warnings/{warningId}: lúc tín hiệu hết, theo đồng hồ máy. */
public record EndWarningRequest(@NotNull Instant endedAt) {
}
