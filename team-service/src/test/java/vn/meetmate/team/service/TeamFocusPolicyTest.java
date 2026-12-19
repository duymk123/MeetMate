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
import vn.meetmate.team.client.FocusCatalog;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.common.BusinessRole;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.OutboxPublisher;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-TEAM-06 Chính sách giám sát mặc định và ngoại lệ ứng dụng. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:focuspolicy;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TeamFocusPolicyTest {
    @Autowired TeamService teams;
    @Autowired TeamMemberService members;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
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
        path = "/api/v1/teams/" + team + "/focus-policy";
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-04 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), member.toString());
        reset(catalog);
        when(catalog.missing(any())).thenReturn(List.of());
    }

    private RequestPostProcessor caller(UUID user) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(user, BusinessRole.USER, null),
                null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private Map<String, Object> body(long version, String level, List<String> exceptions) {
        var body = new LinkedHashMap<String, Object>();
        body.put("focusEnabledByDefault", false);
        body.put("cameraAllowed", false);
        body.put("defaultLevel", level);
        body.put("appExceptions", exceptions);
        body.put("version", version);
        return body;
    }

    private ResultActions save(UUID user, Object body) throws Exception {
        return mvc.perform(put(path).with(caller(user)).contentType(APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @Test
    void newTeamStartsWithDefaultPolicyVisibleToMembers() throws Exception {
        mvc.perform(get(path).with(caller(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.focusEnabledByDefault").value(true))
                .andExpect(jsonPath("$.cameraAllowed").value(true))
                .andExpect(jsonPath("$.defaultLevel").value("MEDIUM"))
                .andExpect(jsonPath("$.appExceptions").isEmpty())
                .andExpect(jsonPath("$.version").value(0));
        mvc.perform(get(path).with(caller(UUID.randomUUID()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/teams/" + UUID.randomUUID() + "/focus-policy").with(caller(owner)))
                .andExpect(status().isNotFound());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
    }

    @Test
    void ownerSavesPolicyAndReplacesExceptions() throws Exception {
        save(owner, body(0, "STRICT", List.of("zalo", "figma", "zalo"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.focusEnabledByDefault").value(false))
                .andExpect(jsonPath("$.cameraAllowed").value(false))
                .andExpect(jsonPath("$.defaultLevel").value("STRICT"))
                .andExpect(jsonPath("$.appExceptions", contains("figma", "zalo")))
                .andExpect(jsonPath("$.version").value(1));
        verify(catalog).missing(argThat(keys -> List.copyOf(keys).equals(List.of("zalo", "figma"))));

        save(owner, body(1, "LIGHT", List.of("youtube"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.appExceptions", contains("youtube"))).andExpect(jsonPath("$.version").value(2));
        mvc.perform(get(path).with(caller(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.defaultLevel").value("LIGHT"))
                .andExpect(jsonPath("$.appExceptions", contains("youtube")));

        // Bỏ hết ngoại lệ thì không cần hỏi focus-service.
        clearInvocations(catalog);
        save(owner, body(2, "MEDIUM", List.of())).andExpect(status().isOk())
                .andExpect(jsonPath("$.appExceptions").isEmpty()).andExpect(jsonPath("$.version").value(3));
        verifyNoInteractions(catalog);
        assertThat(db.queryForObject("SELECT updated_by FROM team_focus_policies WHERE team_id = ?", String.class,
                team.toString())).isEqualTo(owner.toString());
    }

    @Test
    void onlyOwnerWithCurrentVersionMaySave() throws Exception {
        save(member, body(0, "STRICT", List.of("figma"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        save(UUID.randomUUID(), body(0, "STRICT", List.of("figma"))).andExpect(status().isNotFound());
        save(owner, body(5, "STRICT", List.of("figma"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
        verifyNoInteractions(catalog);
        mvc.perform(get(path).with(caller(owner))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.defaultLevel").value("MEDIUM"));
    }

    @Test
    void rejectsKeysOutsideTheCatalog() throws Exception {
        when(catalog.missing(any())).thenReturn(List.of("old-chat"));
        save(owner, body(0, "STRICT", List.of("figma", "old-chat"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_APP_CATEGORY"));
        clearInvocations(catalog);
        // Sai dạng itemKey thì chắc chắn không có trong danh mục, không cần gọi focus-service.
        save(owner, body(0, "STRICT", List.of("YouTube"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_APP_CATEGORY"));
        save(owner, body(0, "STRICT", List.of("youtube,zalo"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_APP_CATEGORY"));
        verifyNoInteractions(catalog);
        mvc.perform(get(path).with(caller(owner))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.appExceptions").isEmpty());
    }

    @Test
    void reportsFocusServiceOutage() throws Exception {
        when(catalog.missing(any())).thenThrow(new BusinessException(ErrorCode.FOCUS_SERVICE_UNAVAILABLE, "x"));
        save(owner, body(0, "STRICT", List.of("figma"))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOCUS_SERVICE_UNAVAILABLE"));
        mvc.perform(get(path).with(caller(owner))).andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void validatesRequestShape() throws Exception {
        save(owner, body(0, "EXTREME", List.of())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        var missingVersion = body(0, "STRICT", List.of());
        missingVersion.remove("version");
        save(owner, missingVersion).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        var missingCamera = body(0, "STRICT", List.of());
        missingCamera.remove("cameraAllowed");
        save(owner, missingCamera).andExpect(status().isBadRequest());
        save(owner, body(0, "STRICT", IntStream.range(0, 51).mapToObj(i -> "app-" + i).toList()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(catalog);
    }

    @Test
    void losingOwnershipDuringCatalogCheckPreventsTheSave() throws Exception {
        when(catalog.missing(any())).thenAnswer(call -> {
            members.transfer(team, owner, member);
            return List.of();
        });
        save(owner, body(0, "STRICT", List.of("figma"))).andExpect(status().isForbidden());
        mvc.perform(get(path).with(caller(member))).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.appExceptions").isEmpty());
    }
}
