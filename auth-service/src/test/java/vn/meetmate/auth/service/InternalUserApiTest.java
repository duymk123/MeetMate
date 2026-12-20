package vn.meetmate.auth.service;

import org.junit.jupiter.api.BeforeAll;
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
import vn.meetmate.auth.client.AvatarStorage;
import vn.meetmate.auth.client.KeycloakClient;
import vn.meetmate.auth.common.Actor;
import vn.meetmate.auth.common.BusinessRole;
import vn.meetmate.auth.common.ServiceCaller;
import vn.meetmate.auth.messaging.OutboxPublisher;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** NEN-AUTH-01: POST /internal/users/batch cho team-service, notification-service. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:authinternal;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InternalUserApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean KeycloakClient keycloak;
    @MockitoBean AvatarStorage avatars;
    @MockitoBean OutboxPublisher publisher;
    private UUID lan;
    private UUID minh;

    @BeforeAll
    void schema() throws Exception {
        AuthTestSchema.create(db);
        lan = AuthTestSchema.insertProfile(db, "lan-" + UUID.randomUUID() + "@meetmate.local", "Nguyễn Thị Lan", "Lan");
        minh = AuthTestSchema.insertProfile(db, "minh-" + UUID.randomUUID() + "@meetmate.local", "Trần Minh", "Minh");
        db.update("UPDATE user_profiles SET avatar_object_key = 'users/minh/a.png' WHERE id = ?", minh.toString());
        AuthTestSchema.disable(db, minh);
    }

    @Test
    void returnsFoundUsersAndSkipsUnknownIds() throws Exception {
        when(avatars.url("users/minh/a.png")).thenReturn("http://localhost:9000/meetmate-avatars/users/minh/a.png");
        batch(service("SVC_TEAM"), lan, minh, UUID.randomUUID()).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].userId", containsInAnyOrder(lan.toString(), minh.toString())))
                .andExpect(jsonPath("$[?(@.userId == '" + lan + "')].displayName").value("Lan"))
                .andExpect(jsonPath("$[?(@.userId == '" + lan + "')].fullName").value("Nguyễn Thị Lan"))
                .andExpect(jsonPath("$[?(@.userId == '" + lan + "')].status").value("ACTIVE"))
                .andExpect(jsonPath("$[?(@.userId == '" + minh + "')].status").value("DISABLED"))
                .andExpect(jsonPath("$[?(@.userId == '" + minh + "')].avatarUrl")
                        .value("http://localhost:9000/meetmate-avatars/users/minh/a.png"));
    }

    @Test
    void notificationServiceIsAllowedAndDuplicateIdsReturnOneRow() throws Exception {
        batch(service("SVC_NOTIFICATION"), lan, lan).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        // task-service lấy tên người phụ trách, người tạo việc (DUY-19 đến DUY-21).
        batch(service("SVC_TASK"), lan).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void emptyOrTooLongListIsRejected() throws Exception {
        batch(service("SVC_TEAM")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        batch(service("SVC_TEAM"), IntStream.range(0, 201).mapToObj(i -> UUID.randomUUID()).toArray(UUID[]::new))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/internal/users/batch").with(service("SVC_TEAM")).contentType(APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void otherCallersAreForbiddenAndAnonymousIsUnauthorized() throws Exception {
        batch(service("SVC_MEETING"), lan).andExpect(status().isForbidden());
        var user = new Actor(lan, BusinessRole.USER, "lan@meetmate.local", "s1");
        batch(authentication(new UsernamePasswordAuthenticationToken(user, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER")))), lan).andExpect(status().isForbidden());
        mvc.perform(post("/internal/users/batch").contentType(APPLICATION_JSON)
                .content("{\"userIds\":[\"" + lan + "\"]}")).andExpect(status().isUnauthorized());
    }

    private ResultActions batch(RequestPostProcessor caller, UUID... ids) throws Exception {
        String list = java.util.Arrays.stream(ids).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return mvc.perform(post("/internal/users/batch").with(caller).contentType(APPLICATION_JSON)
                .content("{\"userIds\":[" + list + "]}"));
    }

    private static RequestPostProcessor service(String role) {
        return authentication(new UsernamePasswordAuthenticationToken(new ServiceCaller("meetmate-x"), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }
}
