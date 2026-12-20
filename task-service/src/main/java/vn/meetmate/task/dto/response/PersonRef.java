package vn.meetmate.task.dto.response;

import java.util.UUID;

/** PersonRef. displayName rỗng khi auth-service không trả được tên. */
public record PersonRef(UUID userId, String displayName, String avatarUrl) {
}
