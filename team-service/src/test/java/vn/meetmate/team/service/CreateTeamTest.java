package vn.meetmate.team.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.service.impl.TeamServiceImpl;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:h2:mem:teams;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TeamServiceImpl.class, ObjectMapper.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CreateTeamTest {
    @Autowired TeamService service;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void schema() throws Exception {
        // Dùng đúng bốn bảng Flyway của use case, bỏ tùy chọn lưu trữ riêng của MySQL.
        String ddl = new ClassPathResource("db/migration/V1__init.sql").getContentAsString(StandardCharsets.UTF_8);
        for (String statement : ddl.replaceAll("(?m)--[^\\r\\n]*", "").split(";")) {
            if (statement.strip().matches("(?s)CREATE TABLE (teams|team_members|team_settings|team_focus_policies) .*")) {
                jdbc.execute(statement.replace(" STORED", "").replaceAll("ENGINE=InnoDB.*", ""));
            }
        }
    }

    @Test
    void createsDefaultsListsOnlyMembershipsAndChecksReplay() {
        UUID user = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        var request = new CreateTeamRequest("Nhóm Z", null, null);
        var result = service.create(user, key, request);
        var team = result.team();
        assertThat(result.created()).isTrue();
        assertThat(team.ownerId()).isEqualTo(user);
        assertThat(team.myRole()).isEqualTo("OWNER");
        assertThat(team.memberCount()).isOne();
        assertThat(team.timezone()).isEqualTo("Asia/Ho_Chi_Minh");
        String id = team.teamId().toString();
        assertThat(jdbc.queryForMap("""
                SELECT llm_mode, transcript_retention_days, minutes_retention_days FROM team_settings
                WHERE team_id = ?""", id)).containsEntry("LLM_MODE", "EXTERNAL_API")
                .containsEntry("TRANSCRIPT_RETENTION_DAYS", 90).containsEntry("MINUTES_RETENTION_DAYS", null);
        assertThat(jdbc.queryForMap("""
                SELECT focus_enabled_by_default, camera_allowed, default_level FROM team_focus_policies
                WHERE team_id = ?""", id)).containsEntry("DEFAULT_LEVEL", "MEDIUM")
                .containsEntry("FOCUS_ENABLED_BY_DEFAULT", true).containsEntry("CAMERA_ALLOWED", true);
        assertThat(service.create(user, key, request).created()).isFalse();
        assertThatThrownBy(() -> service.create(user, key, new CreateTeamRequest("Nhóm khác", null, null)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_REUSED));
        service.create(other, key, request);
        service.create(user, null, new CreateTeamRequest("Nhóm A", null, "UTC"));
        assertThat(service.list(user)).extracting("name").containsExactly("Nhóm A", "Nhóm Z");
        assertThatThrownBy(() -> service.detail(other, team.teamId())).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.create(user, null, new CreateTeamRequest("Nhóm A", null, "+50:00")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    @Test
    void concurrentRetriesCreateExactlyOneGroup() throws Exception {
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        var gate = new CyclicBarrier(2);
        Callable<TeamService.CreateResult> submit = () -> {
            gate.await(5, TimeUnit.SECONDS);
            return service.create(user, key, new CreateTeamRequest("Nhóm song song", null, "UTC"));
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            var a = first.get(10, TimeUnit.SECONDS);
            var b = second.get(10, TimeUnit.SECONDS);
            assertThat(a.team().teamId()).isEqualTo(b.team().teamId());
            assertThat(a.created()).isNotEqualTo(b.created());
            assertThat(service.list(user)).hasSize(1);
        }
    }
}
