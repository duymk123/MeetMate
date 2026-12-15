package vn.meetmate.team.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TeamMember(UUID userId, String displayName, String fullName, String avatarUrl,
                         String role, Instant joinedAt) {}
