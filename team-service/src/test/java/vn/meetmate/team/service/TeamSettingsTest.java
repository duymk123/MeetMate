package vn.meetmate.team.service;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.team.client.AiLlmModes;
import vn.meetmate.team.client.FocusCatalog;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.common.BusinessRole;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.common.LlmMode;
import vn.meetmate.team.common.TeamRole;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.OutboxPublisher;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-TEAM-07 Chọn chế độ LLM và thời gian lưu của nhóm. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:teamsettings;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TeamSettingsTest {
    @Autowired TeamService teams;
    @Autowired TeamMemberService members;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean AiLlmModes llmModes;
    @MockitoBean FocusCatalog catalog;
    @MockitoBean MemberDirectory directory;
    @MockitoBean OutboxPublisher publisher;
    private UUID owner, member, team;
    private String path;

    @BeforeAll
    void schema() throws Exception { TeamTestSchema.create(db); }

    @BeforeEach
    void createGroup() {
        owner = UUID.randomUUID();
        member = UUID.randomUUID();
        team = teams.create(owner, null, new CreateTeamRequest("Nhóm đồ án", null, null)).team().teamId();
        path = "/api/v1/teams/" + team + "/settings";
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-04 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), member.toString());
        reset(llmModes);
        when(llmModes.enabled(any())).thenReturn(true);
    }

    private RequestPostProcessor caller(UUID user) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(user, BusinessRole.USER, null),
                null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private Map<String, Object> body(String mode, Object transcriptDays, Object minutesDays, long version) {
        var body = new LinkedHashMap<String, Object>();
        body.put("llmMode", mode);
        body.put("transcriptRetentionDays", transcriptDays);
        body.put("minutesRetentionDays", minutesDays);
        body.put("version", version);
        return body;
    }

    private ResultActions save(UUID user, Object body) throws Exception {
        return mvc.perform(put(path).with(caller(user)).contentType(APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test
    void newTeamStartsWithDefaultsVisibleToMembers() throws Exception {
        mvc.perform(get(path).with(caller(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"))
                .andExpect(jsonPath("$.transcriptRetentionDays").value(90))
                .andExpect(jsonPath("$.minutesRetentionDays").doesNotExist())
                .andExpect(jsonPath("$.version").value(0));
        mvc.perform(get(path).with(caller(UUID.randomUUID()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/teams/" + UUID.randomUUID() + "/settings").with(caller(owner)))
                .andExpect(status().isNotFound());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    void ownerSwitchesModeAndRetention() throws Exception {
        save(owner, body("INTERNAL", 30, 365, 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.llmMode").value("INTERNAL"))
                .andExpect(jsonPath("$.transcriptRetentionDays").value(30))
                .andExpect(jsonPath("$.minutesRetentionDays").value(365))
                .andExpect(jsonPath("$.version").value(1));
        verify(llmModes).enabled(LlmMode.INTERNAL);

        // Giữ chế độ đang dùng thì không hỏi ai-service; null là không tự xóa biên bản.
        clearInvocations(llmModes);
        save(owner, body("INTERNAL", 365, null, 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.minutesRetentionDays").doesNotExist())
                .andExpect(jsonPath("$.version").value(2));
        verifyNoInteractions(llmModes);
        mvc.perform(get(path).with(caller(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.llmMode").value("INTERNAL"))
                .andExpect(jsonPath("$.transcriptRetentionDays").value(365));
        assertThat(db.queryForMap("""
                SELECT minutes_retention_days, updated_by FROM team_settings WHERE team_id = ?""", team.toString()))
                .containsEntry("MINUTES_RETENTION_DAYS", null).containsEntry("UPDATED_BY", owner.toString());
    }

    @Test
    void onlyOwnerWithCurrentVersionMaySave() throws Exception {
        save(member, body("INTERNAL", 30, null, 0)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        save(UUID.randomUUID(), body("INTERNAL", 30, null, 0)).andExpect(status().isNotFound());
        save(owner, body("INTERNAL", 30, null, 3)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
        verifyNoInteractions(llmModes);
        mvc.perform(get(path).with(caller(owner))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"));
    }

    @Test
    void rejectsModesTheAdminHasNotEnabled() throws Exception {
        when(llmModes.enabled(LlmMode.INTERNAL)).thenReturn(false);
        save(owner, body("INTERNAL", 90, null, 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LLM_MODE_UNAVAILABLE"));
        mvc.perform(get(path).with(caller(owner))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"));
    }

    @Test
    void reportsAiServiceOutageOnlyWhenTheModeChanges() throws Exception {
        when(llmModes.enabled(any())).thenThrow(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE, "x"));
        save(owner, body("INTERNAL", 90, null, 0)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_SERVICE_UNAVAILABLE"));
        save(owner, body("EXTERNAL_API", 180, 180, 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.transcriptRetentionDays").value(180)).andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void validatesValuesAgainstC13() throws Exception {
        save(owner, body("INTERNAL", 60, null, 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        save(owner, body("INTERNAL", 90, 90, 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        save(owner, body("CLOUD", 90, null, 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        save(owner, body("INTERNAL", null, null, 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        // minutesRetentionDays bắt buộc có mặt; muốn không tự xóa thì gửi null.
        var missingMinutes = body("INTERNAL", 90, null, 0);
        missingMinutes.remove("minutesRetentionDays");
        save(owner, missingMinutes).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        var missingVersion = body("INTERNAL", 90, null, 0);
        missingVersion.remove("version");
        save(owner, missingVersion).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        // Giá trị sai thì báo 400 trước, kể cả người không phải OWNER.
        save(member, body("INTERNAL", 45, null, 0)).andExpect(status().isBadRequest());
        verifyNoInteractions(llmModes);
        mvc.perform(get(path).with(caller(owner))).andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void deputyMaySaveButSecretaryMayNot() throws Exception {
        members.changeRole(team, owner, member, TeamRole.SECRETARY);
        save(member, body("INTERNAL", 30, null, 0)).andExpect(status().isForbidden());
        members.changeRole(team, owner, member, TeamRole.DEPUTY);
        save(member, body("INTERNAL", 30, null, 0)).andExpect(status().isOk());
    }

    @Test
    void losingOwnershipDuringModeCheckPreventsTheSave() throws Exception {
        when(llmModes.enabled(any())).thenAnswer(call -> {
            members.transfer(team, owner, member);
            return true;
        });
        save(owner, body("INTERNAL", 30, null, 0)).andExpect(status().isForbidden());
        mvc.perform(get(path).with(caller(member))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"));
    }
}
