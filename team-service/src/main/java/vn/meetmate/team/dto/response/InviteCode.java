package vn.meetmate.team.dto.response;

import java.time.Instant;

public record InviteCode(String code, Instant expiresAt) {}
