package vn.meetmate.team.dto.response;

import java.time.Instant;
import java.util.UUID;

public record IncomingInvitation(UUID invitationId, UUID teamId, String teamName,
                                 String invitedByName, Instant expiresAt) {}
