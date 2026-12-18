package vn.meetmate.team.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
import vn.meetmate.team.dto.response.TeamSettings;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Cài đặt của nhóm: team_focus_policies, team_app_exceptions (UC-TEAM-06) và team_settings (UC-TEAM-07). Mỗi nhóm
 * có sẵn một dòng team_focus_policies và team_settings từ lúc tạo nhóm. Sửa theo version: cập nhật có điều kiện,
 * không khớp thì không ghi.
 */
@Repository
public class TeamSettingsQueries {
    private final NamedParameterJdbcTemplate jdbc;

    public TeamSettingsQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<TeamFocusPolicy> focusPolicy(UUID teamId) {
        String id = teamId.toString();
        return jdbc.query("""
                SELECT focus_enabled_by_default, camera_allowed, default_level, version
                FROM team_focus_policies WHERE team_id = :teamId
                """, Map.of("teamId", id), (row, index) -> new TeamFocusPolicy(
                row.getBoolean("focus_enabled_by_default"), row.getBoolean("camera_allowed"),
                row.getString("default_level"), appExceptions(id), row.getLong("version"))).stream().findFirst();
    }

    private List<String> appExceptions(String teamId) {
        return jdbc.queryForList("""
                SELECT catalog_item_key FROM team_app_exceptions WHERE team_id = :teamId ORDER BY catalog_item_key
                """, Map.of("teamId", teamId), String.class);
    }

    /** @return 1 nếu version khớp và đã ghi, 0 nếu dòng đã bị sửa từ version khác */
    public int updateFocusPolicy(UUID teamId, boolean focusEnabledByDefault, boolean cameraAllowed, String level,
                                 UUID updatedBy, Instant at, long version) {
        return jdbc.update("""
                UPDATE team_focus_policies
                SET focus_enabled_by_default = :enabled, camera_allowed = :camera, default_level = :level,
                    updated_by = :updatedBy, updated_at = :at, version = version + 1
                WHERE team_id = :teamId AND version = :version
                """, new MapSqlParameterSource()
                .addValue("enabled", focusEnabledByDefault).addValue("camera", cameraAllowed).addValue("level", level)
                .addValue("updatedBy", updatedBy.toString()).addValue("at", Timestamp.from(at))
                .addValue("teamId", teamId.toString()).addValue("version", version));
    }

    public Optional<TeamSettings> teamSettings(UUID teamId) {
        return jdbc.query("""
                SELECT llm_mode, transcript_retention_days, minutes_retention_days, version
                FROM team_settings WHERE team_id = :teamId
                """, Map.of("teamId", teamId.toString()), (row, index) -> new TeamSettings(
                row.getString("llm_mode"), row.getInt("transcript_retention_days"),
                row.getObject("minutes_retention_days", Integer.class), row.getLong("version"))).stream().findFirst();
    }

    /** @return 1 nếu version khớp và đã ghi, 0 nếu dòng đã bị sửa từ version khác */
    public int updateTeamSettings(UUID teamId, String llmMode, int transcriptRetentionDays,
                                  Integer minutesRetentionDays, UUID updatedBy, Instant at, long version) {
        return jdbc.update("""
                UPDATE team_settings
                SET llm_mode = :llmMode, transcript_retention_days = :transcript, minutes_retention_days = :minutes,
                    updated_by = :updatedBy, updated_at = :at, version = version + 1
                WHERE team_id = :teamId AND version = :version
                """, new MapSqlParameterSource()
                .addValue("llmMode", llmMode).addValue("transcript", transcriptRetentionDays)
                .addValue("minutes", minutesRetentionDays, Types.INTEGER)
                .addValue("updatedBy", updatedBy.toString()).addValue("at", Timestamp.from(at))
                .addValue("teamId", teamId.toString()).addValue("version", version));
    }

    /** Lưu chính sách là xóa hết rồi thêm lại ngoại lệ, trong transaction của người gọi (docs/database/team). */
    public void replaceAppExceptions(UUID teamId, Collection<String> keys, Instant at) {
        String id = teamId.toString();
        jdbc.update("DELETE FROM team_app_exceptions WHERE team_id = :teamId", Map.of("teamId", id));
        jdbc.batchUpdate("""
                INSERT INTO team_app_exceptions (id, team_id, catalog_item_key, created_at)
                VALUES (:id, :teamId, :key, :at)
                """, keys.stream().map(key -> new MapSqlParameterSource()
                .addValue("id", UUID.randomUUID().toString()).addValue("teamId", id).addValue("key", key)
                .addValue("at", Timestamp.from(at))).toArray(MapSqlParameterSource[]::new));
    }
}
