package vn.meetmate.meeting.repository;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import vn.meetmate.meeting.common.MeetingStatus;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Câu SQL danh sách cuộc họp. Chạy thật trên MySQL ghi ở meeting-service/TIEN-DO.md. */
class MeetingQueriesImplTest {
    private static final UUID VIEWER = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    @Test
    void myMeetingsOnlyRequireActiveParticipantRow() {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = MeetingQueriesImpl.where(
                new MeetingListFilter(VIEWER, null, false, List.of(), null, null, null), params);

        assertThat(where).isEqualTo("WHERE v.id IS NOT NULL\n");
        assertThat(params.getParameterNames()).isEmpty();
    }

    @Test
    void teamFilterWithMinutesOnlyAndAllFilters() {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = MeetingQueriesImpl.where(new MeetingListFilter(VIEWER, TEAM, true,
                List.of(MeetingStatus.ENDED, MeetingStatus.LIVE), Instant.parse("2026-12-14T17:00:00Z"),
                Instant.parse("2026-12-21T17:00:00Z"), "50%_off!"), params);

        assertThat(where).contains("m.team_id = :teamId")
                .contains("(v.id IS NOT NULL OR (m.status = 'ENDED' AND mi.published_version_number IS NOT NULL))")
                .contains("m.status IN (:statuses)")
                .contains("m.scheduled_start_at >= :from")
                .contains("m.scheduled_start_at < :to")
                .contains("m.title LIKE :titlePattern ESCAPE '!'");
        assertThat(params.getValue("teamId")).isEqualTo(TEAM.toString());
        assertThat(params.getValue("statuses")).isEqualTo(List.of("ENDED", "LIVE"));
        assertThat(params.getValue("from")).isEqualTo(LocalDateTime.parse("2026-12-14T17:00:00"));
        assertThat(params.getValue("to")).isEqualTo(LocalDateTime.parse("2026-12-21T17:00:00"));
        assertThat(params.getValue("titlePattern")).isEqualTo("%50!%!_off!!%");
    }

    @Test
    void orderByWhitelistsColumnsAndAddsIdTieBreak() {
        assertThat(MeetingQueriesImpl.orderBy(Sort.by(Sort.Direction.ASC, "scheduledStartAt")))
                .isEqualTo("ORDER BY m.scheduled_start_at ASC, m.id ASC\n");
        assertThat(MeetingQueriesImpl.orderBy(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("scheduledStartAt"))))
                .isEqualTo("ORDER BY m.created_at DESC, m.scheduled_start_at ASC, m.id ASC\n");
        assertThatThrownBy(() -> MeetingQueriesImpl.orderBy(Sort.by("title; DROP TABLE meetings")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void emptyCountSkipsPageQuery() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);

        Page<MeetingSummaryRow> page = new MeetingQueriesImpl(jdbc).findSummaries(
                new MeetingListFilter(VIEWER, null, false, List.of(), null, null, null),
                PageRequest.of(0, 20, Sort.by("scheduledStartAt")));

        assertThat(page.getTotalElements()).isZero();
        verify(jdbc, never()).query(anyString(), any(SqlParameterSource.class), any(RowMapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageQueryUsesLimitOffsetAndViewer() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(45L);
        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);

        Page<MeetingSummaryRow> page = new MeetingQueriesImpl(jdbc).findSummaries(
                new MeetingListFilter(VIEWER, null, false, List.of(), null, null, null),
                PageRequest.of(2, 20, Sort.by("scheduledStartAt")));

        verify(jdbc).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertThat(sql.getValue()).contains("JOIN meeting_participants h ON h.meeting_id = m.id AND h.user_id = m.host_id")
                .contains("v.status <> 'REMOVED'")
                .contains("c.terms_version = m.terms_version")
                .endsWith("ORDER BY m.scheduled_start_at ASC, m.id ASC\nLIMIT :limit OFFSET :offset");
        assertThat(params.getValue().getValue("viewerId")).isEqualTo(VIEWER.toString());
        assertThat(params.getValue().getValue("limit")).isEqualTo(20);
        assertThat(params.getValue().getValue("offset")).isEqualTo(40L);
        assertThat(page.getTotalElements()).isEqualTo(45);
    }
}
