package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.BusinessRole;
import vn.meetmate.focus.common.ServiceCaller;
import vn.meetmate.focus.messaging.OutboxPublisher;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-ADM-03 phần danh mục ứng dụng. Mỗi test dùng khóa mục riêng và đọc phiên bản danh mục trước khi sửa. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admincatalog;MODE=MySQL;DB_CLOSE_DELAY=-1;TIME ZONE=UTC",
        "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false", "meetmate.kafka.listener-auto-startup=false"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminAppCatalogApiTest {
    private static final String ITEMS = "/api/v1/admin/focus/app-catalog/items";
    private static final String PUBLIC = "/api/v1/focus/app-catalog";
    private static final UUID ADMIN = UUID.fromString("99999999-9999-4999-8999-999999999999");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoBean OutboxPublisher publisher;

    @BeforeAll
    void schema() throws Exception {
        FocusTestSchema.create(db);
    }

    private static RequestPostProcessor as(BusinessRole role) {
        return authentication(new UsernamePasswordAuthenticationToken(
                new Actor(role == BusinessRole.ADMIN ? ADMIN : UUID.randomUUID(), role, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static RequestPostProcessor admin() {
        return as(BusinessRole.ADMIN);
    }

    private ObjectNode item(String key, String name, String category, List<String> processes,
                            List<String> keywords) {
        ObjectNode body = json.createObjectNode();
        body.put("itemKey", key);
        body.put("displayName", name);
        body.put("category", category);
        processes.forEach(body.putArray("processNames")::add);
        if (!body.has("processNames")) {
            body.putArray("processNames");
        }
        keywords.forEach(body.withArray("windowTitleKeywords")::add);
        if (!body.has("windowTitleKeywords")) {
            body.putArray("windowTitleKeywords");
        }
        return body;
    }

    private ResultActions create(ObjectNode body) throws Exception {
        return mvc.perform(post(ITEMS).with(admin()).contentType(MediaType.APPLICATION_JSON).content(body.toString()));
    }

    private ResultActions update(String key, ObjectNode body) throws Exception {
        return mvc.perform(put(ITEMS + "/" + key).with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString()));
    }

    private ObjectNode stored(String key) throws Exception {
        JsonNode catalog = json.readTree(mvc.perform(get(ITEMS).with(admin())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        for (JsonNode item : catalog.path("items")) {
            if (item.path("itemKey").asText().equals(key)) {
                return (ObjectNode) item;
            }
        }
        return null;
    }

    private int catalogVersion() {
        return db.queryForObject("SELECT catalog_version FROM focus_settings", Integer.class);
    }

    private long settingsVersion() {
        return db.queryForObject("SELECT version FROM focus_settings", Long.class);
    }

    private JsonNode lastAudit(String key) throws Exception {
        List<String> details = db.queryForList("""
                SELECT CONCAT(action, '|', admin_id, '|', COALESCE(CAST(details AS VARCHAR), ''))
                FROM admin_audit_logs WHERE target_key = ? ORDER BY created_at DESC LIMIT 1""", String.class, key);
        if (details.isEmpty()) {
            return null;
        }
        String[] parts = details.get(0).split("\\|", 3);
        ObjectNode audit = json.createObjectNode();
        audit.put("action", parts[0]);
        audit.put("adminId", parts[1]);
        audit.set("details", json.readTree(parts[2]));
        return audit;
    }

    private int auditCount(String key) {
        return db.queryForObject("SELECT COUNT(*) FROM admin_audit_logs WHERE target_key = ?", Integer.class, key);
    }

    @Test
    void createdItemReachesDesktopAndTeamService() throws Exception {
        int version = catalogVersion();
        long settings = settingsVersion();
        create(item("notion", "  Notion ", "WORK", List.of("Notion.exe", " notion.EXE "), List.of("Notion", "notion")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.itemKey").value("notion"))
                .andExpect(jsonPath("$.displayName").value("Notion"))
                .andExpect(jsonPath("$.processNames", contains("Notion.exe")))
                .andExpect(jsonPath("$.windowTitleKeywords", contains("Notion")))
                .andExpect(jsonPath("$.system").value(false))
                .andExpect(jsonPath("$.version").value(0));
        assertThat(catalogVersion()).isEqualTo(version + 1);
        assertThat(settingsVersion()).isEqualTo(settings);

        mvc.perform(get(PUBLIC).with(as(BusinessRole.USER)))
                .andExpect(header().string("ETag", "\"" + (version + 1) + "\""))
                .andExpect(jsonPath("$.items[?(@.itemKey == 'notion')].category", contains("WORK")));
        mvc.perform(get("/internal/app-catalog/items").param("keys", "notion").with(teamService()))
                .andExpect(jsonPath("$.found", contains("notion")));

        JsonNode audit = lastAudit("notion");
        assertThat(audit.path("action").asText()).isEqualTo("CATALOG_ITEM_CREATED");
        assertThat(audit.path("adminId").asText()).isEqualTo(ADMIN.toString());
        assertThat(audit.path("details").has("before")).isFalse();
        assertThat(audit.path("details").path("after").path("processNames").toString())
                .isEqualTo("[\"Notion.exe\"]");

        create(item("notion", "Notion 2", "WORK", List.of("Notion2.exe"), List.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATALOG_ITEM_EXISTS"));
        assertThat(catalogVersion()).isEqualTo(version + 1);
    }

    @Test
    void identifiersMustBeOwnedByOneItem() throws Exception {
        int version = catalogVersion();
        create(item("zoom-copy", "Zoom copy", "MEETING", List.of("ZOOM.exe", "other.exe"),
                List.of("Other", "youtube")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[*].field",
                        containsInAnyOrder("processNames[0]", "windowTitleKeywords[1]")))
                .andExpect(jsonPath("$.fieldErrors[*].code", containsInAnyOrder("DUPLICATE", "DUPLICATE")))
                .andExpect(jsonPath("$.fieldErrors[*].message",
                        containsInAnyOrder("already used by zoom", "already used by youtube")));
        // Dấu tiếng Việt gõ tổ hợp và dựng sẵn là một từ khóa.
        create(item("trang-a", "Trang A", "OTHER", List.of(), List.of("Tr\u00f2 ch\u01a1i"))).andExpect(status().isCreated());
        create(item("trang-b", "Trang B", "OTHER", List.of(), List.of("TRO\u0300 CHO\u031bI")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("windowTitleKeywords[0]"))
                .andExpect(jsonPath("$.fieldErrors[0].message").value("already used by trang-a"));
        create(item("empty-app", "Empty", "OTHER", List.of(), List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("processNames"))
                .andExpect(jsonPath("$.fieldErrors[0].code").value("IDENTIFIER_REQUIRED"));
        assertThat(catalogVersion()).isEqualTo(version + 1);
    }

    @Test
    void malformedItemsAreRejected() throws Exception {
        ObjectNode body = item("Bad Key", " ", "CHAT", List.of(), List.of("x"));
        create(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        body.put("category", "OTHER");
        create(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("itemKey", "displayName")));
        ObjectNode tooMany = item("many", "Many", "OTHER", List.of(), List.of());
        for (int i = 0; i < 21; i++) {
            tooMany.withArray("processNames").add("app" + i + ".exe");
        }
        tooMany.withArray("windowTitleKeywords").add("   ");
        create(tooMany).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("processNames",
                        "windowTitleKeywords[0]")));
    }

    @Test
    void updateChecksVersionKeyAndSystemCategory() throws Exception {
        create(item("miro", "Miro", "WORK", List.of(), List.of("Miro"))).andExpect(status().isCreated());
        int version = catalogVersion();
        ObjectNode body = stored("miro");
        body.put("displayName", "Miro board");
        body.withArray("windowTitleKeywords").add("miro.com");

        ObjectNode noVersion = body.deepCopy();
        noVersion.remove("version");
        noVersion.put("itemKey", "miro-2");
        update("miro", noVersion).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("itemKey", "version")))
                .andExpect(jsonPath("$.fieldErrors[*].code", containsInAnyOrder("KEY_MISMATCH", "NOT_NULL")));
        ObjectNode stale = body.deepCopy();
        stale.put("version", 5);
        update("miro", stale).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
        // Khóa chữ hoa trên đường dẫn không khớp khóa trong body (body chỉ nhận chữ thường).
        update("MIRO", body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].code").value("KEY_MISMATCH"));
        update("unknown-app", item("unknown-app", "X", "OTHER", List.of("x.exe"), List.of()).put("version", 0))
                .andExpect(status().isNotFound());
        assertThat(catalogVersion()).isEqualTo(version);

        update("miro", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Miro board"))
                .andExpect(jsonPath("$.windowTitleKeywords", contains("Miro", "miro.com")))
                .andExpect(jsonPath("$.version").value(1));
        assertThat(catalogVersion()).isEqualTo(version + 1);
        JsonNode audit = lastAudit("miro");
        assertThat(audit.path("action").asText()).isEqualTo("CATALOG_ITEM_UPDATED");
        assertThat(audit.path("details").path("before").toString())
                .isEqualTo("{\"displayName\":\"Miro\",\"windowTitleKeywords\":[\"Miro\"]}");
        assertThat(audit.path("details").path("after").path("displayName").asText()).isEqualTo("Miro board");

        // Gửi lại y nguyên: không tăng phiên bản, không ghi nhật ký.
        int audits = auditCount("miro");
        ObjectNode same = stored("miro");
        update("miro", same).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertThat(catalogVersion()).isEqualTo(version + 1);
        assertThat(auditCount("miro")).isEqualTo(audits);

        ObjectNode zoom = stored("zoom");
        zoom.put("category", "WORK");
        update("zoom", zoom).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("category"))
                .andExpect(jsonPath("$.fieldErrors[0].code").value("SYSTEM_ITEM"));
        zoom.put("category", "MEETING");
        zoom.withArray("processNames").add("ZoomWorkplace.exe");
        update("zoom", zoom).andExpect(status().isOk())
                .andExpect(jsonPath("$.system").value(true))
                .andExpect(jsonPath("$.processNames", contains("Zoom.exe", "ZoomWorkplace.exe")));
    }

    @Test
    void deleteHidesItemAndRecreateReusesKey() throws Exception {
        create(item("hulu", "Hulu", "VIDEO", List.of(), List.of("Hulu"))).andExpect(status().isCreated());
        int version = catalogVersion();

        mvc.perform(delete(ITEMS + "/zoom").with(admin())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CATALOG_ITEM_PROTECTED"));
        mvc.perform(delete(ITEMS + "/HULU").with(admin())).andExpect(status().isNotFound());
        assertThat(catalogVersion()).isEqualTo(version);

        mvc.perform(delete(ITEMS + "/hulu").with(admin())).andExpect(status().isNoContent());
        assertThat(catalogVersion()).isEqualTo(version + 1);
        assertThat(stored("hulu")).isNull();
        mvc.perform(get("/internal/app-catalog/items").param("keys", "hulu").with(teamService()))
                .andExpect(jsonPath("$.missing", contains("hulu")));
        JsonNode audit = lastAudit("hulu");
        assertThat(audit.path("action").asText()).isEqualTo("CATALOG_ITEM_DELETED");
        assertThat(audit.path("details").path("before").path("displayName").asText()).isEqualTo("Hulu");
        assertThat(audit.path("details").has("after")).isFalse();
        mvc.perform(delete(ITEMS + "/hulu").with(admin())).andExpect(status().isNotFound());

        // Từ khóa của mục đã xóa dùng lại được cho mục khác.
        create(item("hulu-tv", "Hulu TV", "VIDEO", List.of(), List.of("hulu"))).andExpect(status().isCreated());
        create(item("hulu", "Hulu mới", "OTHER", List.of("hulu.exe"), List.of()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.displayName").value("Hulu mới"))
                .andExpect(jsonPath("$.version").value(2));
        assertThat(lastAudit("hulu").path("action").asText()).isEqualTo("CATALOG_ITEM_CREATED");
        mvc.perform(get(PUBLIC).with(as(BusinessRole.USER)))
                .andExpect(jsonPath("$.items[?(@.itemKey == 'hulu')].category", contains("OTHER")));
    }

    @Test
    void onlyAdminsGetIn() throws Exception {
        RequestPostProcessor user = as(BusinessRole.USER);
        ObjectNode body = item("blocked", "Blocked", "OTHER", List.of("blocked.exe"), List.of());
        mvc.perform(get(ITEMS).with(user)).andExpect(status().isForbidden());
        mvc.perform(post(ITEMS).with(user).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(put(ITEMS + "/zoom").with(user).contentType(MediaType.APPLICATION_JSON)
                .content(body.toString())).andExpect(status().isForbidden());
        mvc.perform(delete(ITEMS + "/youtube").with(user)).andExpect(status().isForbidden());
        mvc.perform(delete(ITEMS + "/youtube").with(teamService())).andExpect(status().isForbidden());
        mvc.perform(get(ITEMS)).andExpect(status().isUnauthorized());
        assertThat(stored("youtube")).isNotNull();
    }

    private static RequestPostProcessor teamService() {
        return authentication(new UsernamePasswordAuthenticationToken(new ServiceCaller("meetmate-team-service"), null,
                List.of(new SimpleGrantedAuthority("ROLE_SVC_TEAM"))));
    }
}
