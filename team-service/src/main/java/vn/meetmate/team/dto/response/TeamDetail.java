package vn.meetmate.team.dto.response;

import java.time.Instant;
import java.util.UUID;

public record TeamDetail(UUID teamId, String name, String description, String timezone, UUID ownerId,
                         String myRole, int memberCount, int memberLimit, Instant createdAt, long version) {}
