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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.team.client.AiLlmModes;
import vn.meetmate.team.client.FocusCatalog;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.client.MemberDirectory.Profile;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.common.BusinessRole;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.common.ServiceCaller;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.OutboxPublisher;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** NEN-TEAM-01: /internal/teams/{teamId}/members, /members/{userId}, /meeting-defaults. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:teaminternal;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InternalTeamApiTest {
    @Autowired TeamService teams;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @MockitoBean AiLlmModes llmModes;
    @MockitoBean FocusCatalog catalog;
    @MockitoBean MemberDirectory directory;
    @MockitoBean OutboxPublisher publisher;
    private UUID owner, member, team;

    @BeforeAll
    void schema() throws Exception { TeamTestSchema.create(db); }

    @BeforeEach
    void createGroup() {
        owner = UUID.randomUUID();
        member = UUID.randomUUID();
        team = teams.create(owner, null, new CreateTeamRequest("Nhóm đồ án", null, "Asia/Ho_Chi_Minh")).team().teamId();
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-04 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), member.toString());
        when(directory.profiles(any())).thenAnswer(call -> {
            Set<UUID> ids = call.getArgument(0);
            var result = new java.util.HashMap<UUID, Profile>();
            for (UUID id : ids) {
                result.put(id, id.equals(owner) ? new Profile(owner, "lan@meetmate.local", "Lan")
                        : new Profile(id, "minh@meetmate.local", "Minh"));
            }
            return result;
        });
    }

    @Test
    void membersListsOwnerFirstWithNameAndEmailAndCachesProfiles() throws Exception {
        call(service("SVC_MEETING"), "/members").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].userId").value(owner.toString()))
                .andExpect(jsonPath("$[0].teamId").value(team.toString()))
                .andExpect(jsonPath("$[0].role").value("OWNER"))
                .andExpect(jsonPath("$[0].displayName").value("Lan"))
                .andExpect(jsonPath("$[0].email").value("lan@meetmate.local"))
                .andExpect(jsonPath("$[1].userId").value(member.toString()))
                .andExpect(jsonPath("$[1].role").value("MEMBER"))
                .andExpect(jsonPath("$[1].joinedAt").exists());
        call(service("SVC_NOTIFICATION"), "/members").andExpect(status().isOk());
        // Lần hai lấy hồ sơ từ cache, không gọi auth-service nữa.
        verify(directory, times(1)).profiles(any());
    }

    @Test
    void memberReturnsRoleOrNotATeamMember() throws Exception {
        call(service("SVC_TASK"), "/members/" + member).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MEMBER")).andExpect(jsonPath("$.displayName").value("Minh"));
        call(service("SVC_AI"), "/members/" + UUID.randomUUID()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_A_TEAM_MEMBER"));
    }

    @Test
    void meetingDefaultsCarrySettingsAndFocusPolicy() throws Exception {
        // task-service chụp tên nhóm vào việc (DUY-19, DUY-21).
        call(service("SVC_TASK"), "/meeting-defaults").andExpect(status().isOk())
                .andExpect(jsonPath("$.teamName").value("Nhóm đồ án"));
        call(service("SVC_MEETING"), "/meeting-defaults").andExpect(status().isOk())
                .andExpect(jsonPath("$.teamId").value(team.toString()))
                .andExpect(jsonPath("$.teamName").value("Nhóm đồ án"))
                .andExpect(jsonPath("$.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.llmMode").value("EXTERNAL_API"))
                .andExpect(jsonPath("$.transcriptRetentionDays").isNumber())
                .andExpect(jsonPath("$.focusPolicy.focusEnabledByDefault").isBoolean())
                .andExpect(jsonPath("$.focusPolicy.defaultLevel").isString())
                .andExpect(jsonPath("$.focusPolicy.appExceptions").isArray());
    }

    @Test
    void unknownTeamIsNotFound() throws Exception {
        UUID unknown = UUID.randomUUID();
        for (String path : List.of("/members", "/members/" + member, "/meeting-defaults")) {
            mvc.perform(get("/internal/teams/" + unknown + path).with(service("SVC_MEETING")))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    void authOutageIsServiceUnavailable() throws Exception {
        doThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "auth")).when(directory).profiles(any());
        UUID fresh = UUID.randomUUID();
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-05 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), fresh.toString());
        call(service("SVC_MEETING"), "/members/" + fresh).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
    }

    @Test
    void wrongCallersAreForbidden() throws Exception {
        call(service("SVC_TASK"), "/members").andExpect(status().isForbidden());
        call(service("SVC_NOTIFICATION"), "/members/" + member).andExpect(status().isForbidden());
        call(service("SVC_NOTIFICATION"), "/meeting-defaults").andExpect(status().isForbidden());
        var user = new Actor(owner, BusinessRole.USER, "lan@meetmate.local");
        call(authentication(new UsernamePasswordAuthenticationToken(user, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")))), "/members").andExpect(status().isForbidden());
        mvc.perform(get("/internal/teams/" + team + "/members")).andExpect(status().isUnauthorized());
    }

    private ResultActions call(RequestPostProcessor caller, String path) throws Exception {
        return mvc.perform(get("/internal/teams/" + team + path).with(caller));
    }

    private static RequestPostProcessor service(String role) {
        return authentication(new UsernamePasswordAuthenticationToken(new ServiceCaller("meetmate-x"), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

}
