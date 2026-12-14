package vn.meetmate.team.dto.response;

import vn.meetmate.team.entity.InvitationStatus;
import vn.meetmate.team.entity.TeamInvitation;
import java.time.Instant;
import java.util.UUID;

public record InvitationView(UUID invitationId, String email, InvitationStatus status, UUID invitedBy,
                             Instant createdAt, Instant expiresAt) {
    public static InvitationView from(TeamInvitation row) {
        return new InvitationView(row.getId(), row.getEmail(), row.getStatus(), row.getInvitedBy(),
                row.getCreatedAt(), row.getExpiresAt());
    }
}
