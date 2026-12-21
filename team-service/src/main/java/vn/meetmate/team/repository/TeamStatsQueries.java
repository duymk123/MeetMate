package vn.meetmate.team.repository;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

/** Số đếm cho thống kê admin (UC-ADM-05), không đọc tên hay nội dung nhóm. */
@Repository
public class TeamStatsQueries {
    public record Counts(long totalTeams, long newTeams, long members) {}

    private final NamedParameterJdbcTemplate jdbc;

    public TeamStatsQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Counts counts(Instant since) {
        return jdbc.queryForObject("""
                SELECT (SELECT COUNT(*) FROM teams) AS total,
                       (SELECT COUNT(*) FROM teams WHERE created_at >= :since) AS created,
                       (SELECT COUNT(*) FROM team_members) AS members
                """, Map.of("since", Timestamp.from(since)), (row, index) -> new Counts(row.getLong("total"),
                row.getLong("created"), row.getLong("members")));
    }
}
