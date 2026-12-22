package vn.meetmate.team.service;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.team.client.AiLlmModes;
import vn.meetmate.team.client.FocusCatalog;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.common.BusinessRole;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.messaging.OutboxPublisher;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MINH-31 (UC-ADM-05): GET /api/v1/admin/teams/stats. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:teamstats;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminTeamStatsTest {
    static final String PATH = "/api/v1/admin/teams/stats";

    @Autowired TeamService teams;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @MockitoBean AiLlmModes llmModes;
    @MockitoBean FocusCatalog catalog;
    @MockitoBean MemberDirectory directory;
    @MockitoBean OutboxPublisher publisher;

    @BeforeAll
    void schema() throws Exception {
        TeamTestSchema.create(db);
    }

    @BeforeEach
    void clean() {
        for (String table : new String[]{"team_app_exceptions", "team_focus_policies", "team_settings",
                "team_invite_codes", "team_invitations", "team_members", "outbox_events", "teams"}) {
            db.update("DELETE FROM " + table);
        }
    }

    @Test
    void zeroTeamsGiveZeroAverage() throws Exception {
        mvc.perform(get(PATH).with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("30d"))
                .andExpect(jsonPath("$.totalTeams").value(0))
                .andExpect(jsonPath("$.newTeams").value(0))
                .andExpect(jsonPath("$.llmModeCounts.EXTERNAL_API").value(0))
                .andExpect(jsonPath("$.llmModeCounts.INTERNAL").value(0))
                .andExpect(jsonPath("$.averageMembers").value(0.0));
    }

    @Test
    void countsTeamsInPeriodAndAverageMembersOfAllTeams() throws Exception {
        UUID first = create();
        create();
        UUID old = create();
        db.update("UPDATE team_settings SET llm_mode = 'INTERNAL' WHERE team_id = ?", old.toString());
        addMember(first);
        addMember(first);
        // Nhóm tạo từ lâu vẫn tính vào tổng và trung bình, không tính vào newTeams.
        db.update("UPDATE teams SET created_at = TIMESTAMP '2020-01-01 00:00:00' WHERE id = ?", old.toString());

        // 3 nhóm, 5 thành viên: 1,67 làm tròn 1,7.
        mvc.perform(get(PATH).param("period", "7d").with(admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("7d"))
                .andExpect(jsonPath("$.totalTeams").value(3))
                .andExpect(jsonPath("$.newTeams").value(2))
                .andExpect(jsonPath("$.llmModeCounts.EXTERNAL_API").value(2))
                .andExpect(jsonPath("$.llmModeCounts.INTERNAL").value(1))
                .andExpect(jsonPath("$.averageMembers").value(1.7))
                // Chỉ số đếm, không có tên nhóm (BR-ADM-01).
                .andExpect(jsonPath("$.name").doesNotExist());
    }

    @Test
    void wrongPeriodAndNonAdminsAreRejected() throws Exception {
        mvc.perform(get(PATH).param("period", "365d").with(admin())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get(PATH).with(user())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    private UUID create() {
        return teams.create(UUID.randomUUID(), null, new CreateTeamRequest("Nhóm đồ án", null, null)).team().teamId();
    }

    private void addMember(UUID team) {
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-04 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), UUID.randomUUID().toString());
    }

    private static RequestPostProcessor admin() {
        return authentication(new UsernamePasswordAuthenticationToken(
                new Actor(UUID.randomUUID(), BusinessRole.ADMIN, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    private static RequestPostProcessor user() {
        return authentication(new UsernamePasswordAuthenticationToken(
                new Actor(UUID.randomUUID(), BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
