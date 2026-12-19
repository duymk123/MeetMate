package vn.meetmate.focus.controller;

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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.BusinessRole;
import vn.meetmate.focus.common.ServiceCaller;
import vn.meetmate.focus.messaging.OutboxPublisher;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.emptyString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:appcatalog;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AppCatalogApiTest {
    private static final String INTERNAL = "/internal/app-catalog/items";
    private static final String PUBLIC = "/api/v1/focus/app-catalog";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean OutboxPublisher publisher;

    @BeforeAll
    void schema() throws Exception {
        FocusTestSchema.create(db);
        // Mục admin đã xóa (UC-ADM-03): ngoại lệ dùng mục này tự mất.
        db.update("""
                INSERT INTO app_catalog_items (item_key, display_name, category, process_names, window_title_keywords,
                  is_system, active, created_at, updated_at)
                VALUES ('old-chat', 'Old chat', 'SOCIAL', JSON_ARRAY(), JSON_ARRAY('Old chat'), FALSE, FALSE,
                  CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
                """);
    }

    private static RequestPostProcessor service(String clientId, String role) {
        return authentication(new UsernamePasswordAuthenticationToken(new ServiceCaller(clientId), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static RequestPostProcessor teamService() {
        return service("meetmate-team-service", "SVC_TEAM");
    }

    private static RequestPostProcessor user() {
        return authentication(new UsernamePasswordAuthenticationToken(
                new Actor(UUID.randomUUID(), BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    @Test
    void splitsKnownAndUnknownKeysInRequestOrder() throws Exception {
        mvc.perform(get(INTERNAL).param("keys", "youtube,unknown-app,zalo,old-chat,YouTube,youtube").with(teamService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found", contains("youtube", "zalo")))
                .andExpect(jsonPath("$.missing", contains("unknown-app", "old-chat", "YouTube")));
        mvc.perform(get(INTERNAL).param("keys", "figma").param("keys", "zoom").with(teamService()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found", contains("figma", "zoom")))
                .andExpect(jsonPath("$.missing").isEmpty());
    }

    @Test
    void acceptsAtMostFiftyKeys() throws Exception {
        String fifty = IntStream.range(0, 50).mapToObj(i -> "app-" + i).collect(Collectors.joining(","));
        mvc.perform(get(INTERNAL).param("keys", fifty).with(teamService()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.missing.length()").value(50));
        mvc.perform(get(INTERNAL).param("keys", fifty + ",app-50").with(teamService()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get(INTERNAL).with(teamService()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void onlyTeamServiceMayCheckKeys() throws Exception {
        mvc.perform(get(INTERNAL).param("keys", "youtube")).andExpect(status().isUnauthorized());
        mvc.perform(get(INTERNAL).param("keys", "youtube").with(user())).andExpect(status().isForbidden());
        mvc.perform(get(INTERNAL).param("keys", "youtube").with(service("meetmate-meeting-service", "SVC_MEETING")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void returnsSeededCatalogWithVersionTag() throws Exception {
        mvc.perform(get(PUBLIC).with(user()))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""))
                .andExpect(jsonPath("$.catalogVersion").value(1))
                .andExpect(jsonPath("$.items.length()").value(17))
                .andExpect(jsonPath("$.items[?(@.system == true)].itemKey",
                        containsInAnyOrder("zoom", "teams", "google-meet")))
                .andExpect(jsonPath("$.items[?(@.itemKey == 'teams')].processNames[*]",
                        contains("ms-teams.exe", "Teams.exe")))
                .andExpect(jsonPath("$.items[?(@.itemKey == 'google-docs')].windowTitleKeywords[*]",
                        contains("Google Docs", "Google Sheets", "Google Slides")))
                .andExpect(jsonPath("$.items[?(@.itemKey == 'youtube')].category", contains("VIDEO")))
                .andExpect(jsonPath("$.items[?(@.itemKey == 'old-chat')]").isEmpty());
        mvc.perform(get(PUBLIC).with(user()).header("If-None-Match", "\"1\""))
                .andExpect(status().isNotModified()).andExpect(content().string(emptyString()));
        mvc.perform(get(PUBLIC).with(user()).header("If-None-Match", "\"0\"")).andExpect(status().isOk());
        mvc.perform(get(PUBLIC)).andExpect(status().isUnauthorized());
    }
}
