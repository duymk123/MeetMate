package vn.meetmate.team.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.common.BusinessRole;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.entity.OutboxEvent;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.OutboxPublisher;
import vn.meetmate.team.repository.OutboxEventRepository;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-TEAM-05 Rời nhóm. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:teamleave;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TeamLeaveTest {
    @Autowired TeamService teams;
    @Autowired TeamMemberService members;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired OutboxEventRepository outbox;
    @Autowired ObjectMapper json;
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
        path = "/api/v1/teams/" + team;
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-04 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), member.toString());
    }

    private RequestPostProcessor caller(UUID user) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(user, BusinessRole.USER, null),
                null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private List<OutboxEvent> events() {
        return outbox.findAll().stream().filter(e -> team.equals(e.getAggregateId())).toList();
    }

    @Test
    void memberLeavesAndOneLeftEventIsWritten() throws Exception {
        mvc.perform(post(path + "/leave").with(caller(member))).andExpect(status().isNoContent());
        mvc.perform(get(path).with(caller(member))).andExpect(status().isNotFound());
        mvc.perform(post(path + "/leave").with(caller(member))).andExpect(status().isNotFound());
        assertThat(teams.list(member)).isEmpty();
        assertThat(teams.detail(owner, team).memberCount()).isEqualTo(1);

        var emitted = events();
        assertThat(emitted).hasSize(1);
        assertThat(emitted.getFirst().getEventType()).isEqualTo("team.member-removed");
        var payload = json.readTree(emitted.getFirst().getPayload());
        assertThat(payload.get("eventType").asText()).isEqualTo("team.member-removed");
        assertThat(payload.get("messageId").asText()).isEqualTo(emitted.getFirst().getId().toString());
        assertThat(payload.get("teamId").asText()).isEqualTo(team.toString());
        assertThat(payload.get("teamName").asText()).isEqualTo("Nhóm đồ án");
        assertThat(payload.get("userId").asText()).isEqualTo(member.toString());
        assertThat(payload.get("reason").asText()).isEqualTo("LEFT");
        assertThat(payload.get("removedBy").asText()).isEqualTo(member.toString());
        assertThat(payload.get("ownerId").asText()).isEqualTo(owner.toString());
    }

    @Test
    void ownerCannotLeaveBeforeTransferringOwnership() throws Exception {
        mvc.perform(post(path + "/leave").with(caller(owner))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OWNER_CANNOT_LEAVE"));
        assertThat(teams.detail(owner, team).myRole()).isEqualTo("OWNER");
        assertThat(teams.detail(owner, team).memberCount()).isEqualTo(2);

        // Sau khi chuyển quyền, trưởng nhóm cũ là MEMBER và rời được.
        members.transfer(team, owner, member);
        mvc.perform(post(path + "/leave").with(caller(owner))).andExpect(status().isNoContent());
        var payload = json.readTree(events().getFirst().getPayload());
        assertThat(payload.get("userId").asText()).isEqualTo(owner.toString());
        assertThat(payload.get("ownerId").asText()).isEqualTo(member.toString());
        assertThat(events()).hasSize(1);
    }

    @Test
    void outsidersAndMissingTeamsGetNotFound() throws Exception {
        mvc.perform(post(path + "/leave").with(caller(UUID.randomUUID()))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(post("/api/v1/teams/" + UUID.randomUUID() + "/leave").with(caller(member)))
                .andExpect(status().isNotFound());
        mvc.perform(post(path + "/leave")).andExpect(status().isUnauthorized());
        assertThat(events()).isEmpty();
        assertThat(teams.detail(member, team).myRole()).isEqualTo("MEMBER");
    }

    @Test
    void keepsMembershipWhenEventCannotBeSaved() {
        db.execute("ALTER TABLE outbox_events ADD CONSTRAINT test_leave_failure CHECK (aggregate_id <> '" + team + "')");
        try {
            assertThatThrownBy(() -> members.leave(team, member)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            db.execute("ALTER TABLE outbox_events DROP CONSTRAINT test_leave_failure");
        }
        assertThat(teams.detail(member, team).myRole()).isEqualTo("MEMBER");
        assertThat(events()).isEmpty();
    }

    @Test
    void leavingWhileOwnerRemovesWritesOneEvent() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var leave = pool.submit(() -> at(start, () -> members.leave(team, member)));
            var remove = pool.submit(() -> at(start, () -> members.remove(team, owner, member)));
            assertThat(List.of(leave.get(10, TimeUnit.SECONDS), remove.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", "NOT_FOUND");
        }
        assertThat(events()).hasSize(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM team_members WHERE team_id = ?", Integer.class,
                team.toString())).isEqualTo(1);
    }

    private String at(CyclicBarrier start, Runnable action) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            action.run();
            return "OK";
        } catch (BusinessException error) {
            return error.getErrorCode().name();
        }
    }
}
