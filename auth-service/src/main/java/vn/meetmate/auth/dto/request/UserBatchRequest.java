package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Body của POST /internal/users/batch: 1 đến 200 userId. */
public record UserBatchRequest(@NotNull @Size(min = 1, max = 200) List<@NotNull UUID> userIds) {
}
