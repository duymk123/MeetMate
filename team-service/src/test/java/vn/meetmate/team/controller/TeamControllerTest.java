package vn.meetmate.team.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.common.BusinessRole;
import vn.meetmate.team.config.SecurityConfig;
import vn.meetmate.team.config.SecurityProperties;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.service.TeamService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TeamController.class)
@Import({SecurityConfig.class, TeamControllerTest.Config.class})
class TeamControllerTest {
    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {}
    @Autowired MockMvc mvc;
    @MockitoBean TeamService teams;
    private final UUID user = UUID.randomUUID();
    private final String path = "/api/v1/teams";

    private RequestPostProcessor caller() {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(user, BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @Test
    void requiresLoginAndValidBodyAndKey() throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).with(caller()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post(path).with(caller()).header("Idempotency-Key", "invalid")
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Nhóm A\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(teams);
    }

    @Test
    void returnsCreatedThenOkOnReplay() throws Exception {
        UUID key = UUID.randomUUID();
        var team = new TeamDetail(UUID.randomUUID(), "Demo", null, "UTC", user, "OWNER", 1, 50, Instant.now(), 0);
        when(teams.create(user, key, new CreateTeamRequest("Demo", null, "UTC"))).thenReturn(
                new TeamService.CreateResult(team, true), new TeamService.CreateResult(team, false));
        for (int expected : List.of(201, 200)) {
            mvc.perform(post(path).with(caller()).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Demo\",\"timezone\":\"UTC\"}"))
                    .andExpect(status().is(expected)).andExpect(jsonPath("$.teamId").value(team.teamId().toString()))
                    .andExpect(jsonPath("$.myRole").value("OWNER"));
        }
    }
}
