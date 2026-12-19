package vn.meetmate.meeting.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ProcessingStatus;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Danh sách cuộc họp bằng một câu SQL (docs/database/meeting/README.md, mục "Quy tắc đọc"):
 * người gọi xem được khi có dòng meeting_participants chưa REMOVED; người không được mời thấy cuộc họp ENDED của
 * nhóm khi minutes.published_version_number không NULL (V10). Cột DATETIME(6) lưu UTC nên đọc bằng LocalDateTime
 * rồi gắn UTC, không phụ thuộc múi giờ JVM.
 */
public class MeetingQueriesImpl implements MeetingQueries {
    /** Thuộc tính sort được phép (OpenAPI listTeamMeetings) và cột tương ứng. */
    static final Map<String, String> SORT_COLUMNS = Map.of(
            "scheduledStartAt", "m.scheduled_start_at",
            "createdAt", "m.created_at");
    private static final char LIKE_ESCAPE = '!';

    private static final String SELECT = """
            SELECT m.id, m.team_id, m.team_name, m.title, m.status, m.capture_mode, m.scheduled_start_at,
                   m.started_at, m.ended_at, m.timezone, m.host_id, h.display_name AS host_name,
                   (v.id IS NOT NULL) AS invited,
                   EXISTS (SELECT 1 FROM meeting_consents c
                           WHERE c.meeting_id = m.id AND c.user_id = :viewerId
                             AND c.terms_version = m.terms_version) AS consented,
                   m.processing_status, mi.status AS minutes_status
            FROM meetings m
            JOIN meeting_participants h ON h.meeting_id = m.id AND h.user_id = m.host_id
            """;
    private static final String COUNT = "SELECT COUNT(*) FROM meetings m\n";
    private static final String VIEWER_JOINS = """
            LEFT JOIN meeting_participants v
                   ON v.meeting_id = m.id AND v.user_id = :viewerId AND v.status <> 'REMOVED'
            LEFT JOIN minutes mi ON mi.meeting_id = m.id
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public MeetingQueriesImpl(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Page<MeetingSummaryRow> findSummaries(MeetingListFilter filter, Pageable pageable) {
        MapSqlParameterSource params = new MapSqlParameterSource("viewerId", filter.viewerId().toString());
        String where = where(filter, params);

        Long total = jdbc.queryForObject(COUNT + VIEWER_JOINS + where, params, Long.class);
        if (total == null || total == 0 || pageable.getOffset() >= total) {
            return new PageImpl<>(List.of(), pageable, total == null ? 0 : total);
        }
        params.addValue("limit", pageable.getPageSize());
        params.addValue("offset", pageable.getOffset());
        String sql = SELECT + VIEWER_JOINS + where + orderBy(pageable.getSort()) + "LIMIT :limit OFFSET :offset";
        List<MeetingSummaryRow> rows = jdbc.query(sql, params, ROW_MAPPER);
        return new PageImpl<>(rows, pageable, total);
    }

    static String where(MeetingListFilter filter, MapSqlParameterSource params) {
        List<String> conditions = new ArrayList<>();
        if (filter.teamId() != null) {
            conditions.add("m.team_id = :teamId");
            params.addValue("teamId", filter.teamId().toString());
        }
        conditions.add(filter.includeMinutesOnly()
                ? "(v.id IS NOT NULL OR (m.status = 'ENDED' AND mi.published_version_number IS NOT NULL))"
                : "v.id IS NOT NULL");
        if (!filter.statuses().isEmpty()) {
            conditions.add("m.status IN (:statuses)");
            params.addValue("statuses", filter.statuses().stream().map(Enum::name).toList());
        }
        if (filter.from() != null) {
            conditions.add("m.scheduled_start_at >= :from");
            params.addValue("from", utc(filter.from()));
        }
        if (filter.to() != null) {
            conditions.add("m.scheduled_start_at < :to");
            params.addValue("to", utc(filter.to()));
        }
        if (filter.titleQuery() != null) {
            // Collation utf8mb4_0900_ai_ci: không phân biệt hoa thường và dấu.
            conditions.add("m.title LIKE :titlePattern ESCAPE '" + LIKE_ESCAPE + "'");
            params.addValue("titlePattern", "%" + escapeLike(filter.titleQuery()) + "%");
        }
        return "WHERE " + String.join("\n  AND ", conditions) + "\n";
    }

    /** Chỉ dùng cột trong SORT_COLUMNS; thuộc tính lạ đã bị service từ chối. id cuối cùng để thứ tự ổn định. */
    static String orderBy(Sort sort) {
        List<String> parts = new ArrayList<>();
        for (Sort.Order order : sort) {
            String column = SORT_COLUMNS.get(order.getProperty());
            if (column == null) {
                throw new IllegalArgumentException("Unsupported sort property " + order.getProperty());
            }
            parts.add(column + (order.isAscending() ? " ASC" : " DESC"));
        }
        parts.add("m.id ASC");
        return "ORDER BY " + String.join(", ", parts) + "\n";
    }

    static String escapeLike(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (char ch : value.toCharArray()) {
            if (ch == LIKE_ESCAPE || ch == '%' || ch == '_') {
                escaped.append(LIKE_ESCAPE);
            }
            escaped.append(ch);
        }
        return escaped.toString();
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static final RowMapper<MeetingSummaryRow> ROW_MAPPER = (rs, rowNum) -> new MeetingSummaryRow(
            UUID.fromString(rs.getString("id")),
            UUID.fromString(rs.getString("team_id")),
            rs.getString("team_name"),
            rs.getString("title"),
            MeetingStatus.valueOf(rs.getString("status")),
            CaptureMode.valueOf(rs.getString("capture_mode")),
            instant(rs, "scheduled_start_at"),
            instant(rs, "started_at"),
            instant(rs, "ended_at"),
            rs.getString("timezone"),
            UUID.fromString(rs.getString("host_id")),
            rs.getString("host_name"),
            rs.getBoolean("invited"),
            rs.getBoolean("consented"),
            ProcessingStatus.valueOf(rs.getString("processing_status")),
            rs.getString("minutes_status") == null ? null : MinutesStatus.valueOf(rs.getString("minutes_status")));

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
