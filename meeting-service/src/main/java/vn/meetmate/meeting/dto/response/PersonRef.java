package vn.meetmate.meeting.dto.response;

import java.util.UUID;

/** PersonRef. avatarUrl chưa có nguồn ở meeting-service nên luôn null. */
public record PersonRef(UUID userId, String displayName, String avatarUrl) {
}
