package vn.meetmate.team.dto.response;

import java.util.UUID;

public record TeamSummary(UUID teamId, String name, String myRole, int memberCount) {}
