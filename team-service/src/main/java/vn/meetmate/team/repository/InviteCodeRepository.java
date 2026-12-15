package vn.meetmate.team.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;

@Repository
public class InviteCodeRepository {
    private final JdbcClient db;

    public InviteCodeRepository(JdbcClient db) { this.db = db; }

    public record CodeRow(UUID teamId, String status, Instant expiresAt) {}

    public Optional<CodeRow> find(String code) {
        return db.sql("SELECT team_id, status, expires_at FROM team_invite_codes WHERE code = ?")
                .param(code).query((rs, n) -> new CodeRow(UUID.fromString(rs.getString("team_id")),
                        rs.getString("status"), rs.getTimestamp("expires_at").toInstant())).optional();
    }

    public void replaceActive(UUID teamId, Instant now) { retire(teamId, "REPLACED", now); }
    public void disableActive(UUID teamId, Instant now) { retire(teamId, "DISABLED", now); }

    private void retire(UUID teamId, String status, Instant now) {
        db.sql("""
                UPDATE team_invite_codes SET status = ?, updated_at = ?
                WHERE team_id = ? AND status = 'ACTIVE'
                """).params(status, Timestamp.from(now), teamId.toString()).update();
    }

    public void insert(UUID teamId, String code, UUID sender, Instant now, Instant expiry) {
        db.sql("""
                INSERT INTO team_invite_codes (id, team_id, code, status, expires_at, created_by, created_at, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', ?, ?, ?, ?)
                """).params(UUID.randomUUID().toString(), teamId.toString(), code, Timestamp.from(expiry),
                        sender.toString(), Timestamp.from(now), Timestamp.from(now)).update();
    }
}
