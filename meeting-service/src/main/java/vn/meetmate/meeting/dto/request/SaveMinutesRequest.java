package vn.meetmate.meeting.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import vn.meetmate.meeting.dto.MinutesContent;

/**
 * Body PUT /meetings/{id}/minutes (UC-SUM-03). baseVersionNumber null khi viết biên bản rỗng lần đầu.
 * actionItemIds trong content là readOnly nên bị bỏ qua.
 */
public record SaveMinutesRequest(@Positive Integer baseVersionNumber,
                                 @NotNull @Valid MinutesContent content) {
}
