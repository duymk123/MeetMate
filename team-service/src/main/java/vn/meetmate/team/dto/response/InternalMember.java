package vn.meetmate.team.dto.response;

import java.time.Instant;
import java.util.UUID;

/** InternalMember (OpenAPI team-service): thành viên kèm tên hiển thị, email cho service khác. */
public record InternalMember(UUID teamId, UUID userId, String role, String displayName, String email,
                             Instant joinedAt) {
}
