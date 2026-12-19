package vn.meetmate.meeting.dto.request;

import jakarta.validation.constraints.Size;

/** Body POST /meetings/{id}/bookmarks; cả body và note đều tùy chọn (UC-MEET-08). note không log (P13). */
public record CreateBookmarkRequest(@Size(max = 200) String note) {
}
