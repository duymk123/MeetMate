package vn.meetmate.team.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.*;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.OutboxPublisher;
import vn.meetmate.team.repository.OutboxEventRepository;

import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:membermgmt;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TeamMemberManagementTest {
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
        addMember(member);
    }

    private void addMember(UUID id) {
        db.update("""
                INSERT INTO team_members(id, team_id, user_id, role, joined_via, joined_at)
                VALUES (?, ?, ?, 'MEMBER', 'INVITE_CODE', TIMESTAMP '2026-03-04 08:00:00')
                """, UUID.randomUUID().toString(), team.toString(), id.toString());
    }

    private RequestPostProcessor caller(UUID user) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(user, BusinessRole.USER, null),
                null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private String body(UUID target) throws Exception { return json.writeValueAsString(Map.of("newOwnerId", target)); }

    @Test
    void listsOwnerFirstAndReadsDisplayProfilesInOneRequest() throws Exception {
        when(directory.profiles(Set.of(owner, member))).thenReturn(Map.of(
                owner, new MemberDirectory.Profile(owner, "nam@example.com", "Nam"),
                member, new MemberDirectory.Profile(member, "ha@example.com", "Hà", "Lê Hà", "https://example.com/ha.png")));
        mvc.perform(get(path + "/members").with(caller(member))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].role").value("OWNER"))
                .andExpect(jsonPath("$[0].userId").value(owner.toString())).andExpect(jsonPath("$[1].displayName").value("Hà"))
                .andExpect(jsonPath("$[1].fullName").value("Lê Hà")).andExpect(jsonPath("$[1].avatarUrl").value("https://example.com/ha.png"))
                .andExpect(jsonPath("$[1].joinedAt").value("2026-03-04T08:00:00Z")).andExpect(jsonPath("$[1].email").doesNotExist());
        mvc.perform(get(path + "/members").with(caller(UUID.randomUUID()))).andExpect(status().isNotFound());
        mvc.perform(get(path + "/members")).andExpect(status().isUnauthorized());
        verify(directory, times(1)).profiles(anySet());
    }

    @Test
    void removesMembershipAndWritesExactlyOneContractEvent() throws Exception {
        mvc.perform(delete(path + "/members/" + owner).with(caller(owner))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_REMOVE_SELF"));
        mvc.perform(delete(path + "/members/" + member).with(caller(member))).andExpect(status().isForbidden());
        mvc.perform(delete(path + "/members/" + member).with(caller(owner))).andExpect(status().isNoContent());
        mvc.perform(delete(path + "/members/" + member).with(caller(owner))).andExpect(status().isNotFound());
        mvc.perform(get(path).with(caller(member))).andExpect(status().isNotFound());
        assertThat(teams.list(member)).isEmpty();
        var emitted = outbox.findAll().stream().filter(e -> team.equals(e.getAggregateId())).toList();
        assertThat(emitted).hasSize(1);
        var event = emitted.getFirst();
        var payload = json.readTree(event.getPayload());
        assertThat(event.getEventType()).isEqualTo("team.member-removed");
        assertThat(payload.get("teamId").asText()).isEqualTo(team.toString());
        assertThat(payload.get("teamName").asText()).isEqualTo("Nhóm đồ án");
        assertThat(payload.get("removedBy").asText()).isEqualTo(owner.toString());
        assertThat(payload.get("ownerId").asText()).isEqualTo(owner.toString());
        assertThat(payload.get("reason").asText()).isEqualTo("REMOVED_BY_OWNER");
        assertThat(payload.get("userId").asText()).isEqualTo(member.toString());
        verifyNoInteractions(directory);
    }

    @Test
    void hidesRosterIfViewerIsRemovedDuringProfileLookup() throws Exception {
        when(directory.profiles(Set.of(owner, member))).thenAnswer(request -> {
            members.remove(team, owner, member);
            return Map.of(owner, new MemberDirectory.Profile(owner, "nam@example.com", "Nam"),
                    member, new MemberDirectory.Profile(member, "ha@example.com", "Hà"));
        });
        mvc.perform(get(path + "/members").with(caller(member))).andExpect(status().isNotFound());
    }

    @Test
    void rollsBackRemovalWhenEventCannotBeSaved() {
        db.execute("ALTER TABLE outbox_events ADD CONSTRAINT test_outbox_failure CHECK (aggregate_id <> '" + team + "')");
        try {
            assertThatThrownBy(() -> members.remove(team, owner, member)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            db.execute("ALTER TABLE outbox_events DROP CONSTRAINT test_outbox_failure");
        }
        assertThat(teams.detail(member, team).myRole()).isEqualTo("MEMBER");
        assertThat(outbox.findAll()).noneMatch(e -> team.equals(e.getAggregateId()));
    }

    @Test
    void transfersOwnershipAndRollsBackWhenTheTargetIsMissing() throws Exception {
        mvc.perform(post(path + "/ownership-transfer").with(caller(owner)).contentType(APPLICATION_JSON)
                .content(body(UUID.randomUUID()))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NOT_A_TEAM_MEMBER"));
        assertThat(teams.detail(owner, team).myRole()).isEqualTo("OWNER");
        mvc.perform(post(path + "/ownership-transfer").with(caller(owner)).contentType(APPLICATION_JSON)
                .content(body(owner))).andExpect(status().isBadRequest());
        mvc.perform(post(path + "/ownership-transfer").with(caller(owner)).contentType(APPLICATION_JSON)
                .content(body(member))).andExpect(status().isOk()).andExpect(jsonPath("$.myRole").value("MEMBER"))
                .andExpect(jsonPath("$.ownerId").value(member.toString())).andExpect(jsonPath("$.memberCount").value(2));
        mvc.perform(delete(path + "/members/" + member).with(caller(owner))).andExpect(status().isForbidden());
        assertThat(teams.detail(member, team).myRole()).isEqualTo("OWNER");
        assertThat(outbox.findAll()).noneMatch(e -> team.equals(e.getAggregateId()));
    }

    private org.springframework.test.web.servlet.ResultActions changeRole(UUID actor, UUID target, String role) throws Exception {
        return mvc.perform(put(path + "/members/" + target + "/role").with(caller(actor)).contentType(APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("role", role))));
    }

    @Test
    void onlyOwnerAssignsRolesAndOwnerRoleOnlyMovesByTransfer() throws Exception {
        for (String role : List.of("DEPUTY", "SECRETARY", "SECRETARY", "MEMBER", "DEPUTY")) {
            changeRole(owner, member, role).andExpect(status().isNoContent());
            assertThat(teams.detail(member, team).myRole()).isEqualTo(role);
        }
        UUID third = UUID.randomUUID();
        addMember(third);
        changeRole(member, third, "DEPUTY").andExpect(status().isForbidden());
        changeRole(third, member, "MEMBER").andExpect(status().isForbidden());
        changeRole(UUID.randomUUID(), member, "MEMBER").andExpect(status().isNotFound());
        changeRole(owner, UUID.randomUUID(), "DEPUTY").andExpect(status().isNotFound());
        changeRole(owner, owner, "MEMBER").andExpect(status().isBadRequest());
        changeRole(owner, member, "OWNER").andExpect(status().isBadRequest());
        changeRole(owner, member, "BOSS").andExpect(status().isBadRequest());
        assertThat(teams.detail(owner, team).myRole()).isEqualTo("OWNER");
        // Chuyển quyền được cho người đang là phó nhóm.
        mvc.perform(post(path + "/ownership-transfer").with(caller(owner)).contentType(APPLICATION_JSON)
                .content(body(member))).andExpect(status().isOk()).andExpect(jsonPath("$.myRole").value("MEMBER"));
        assertThat(teams.detail(member, team).myRole()).isEqualTo("OWNER");
    }

    @Test
    void deputyRemovesOnlySecretariesAndMembers() throws Exception {
        UUID deputy = UUID.randomUUID(), otherDeputy = UUID.randomUUID(), secretary = UUID.randomUUID();
        for (UUID id : List.of(deputy, otherDeputy, secretary)) addMember(id);
        members.changeRole(team, owner, deputy, TeamRole.DEPUTY);
        members.changeRole(team, owner, otherDeputy, TeamRole.DEPUTY);
        members.changeRole(team, owner, secretary, TeamRole.SECRETARY);

        mvc.perform(delete(path + "/members/" + member).with(caller(secretary))).andExpect(status().isForbidden());
        mvc.perform(delete(path + "/members/" + owner).with(caller(deputy))).andExpect(status().isForbidden());
        mvc.perform(delete(path + "/members/" + otherDeputy).with(caller(deputy))).andExpect(status().isForbidden());
        mvc.perform(delete(path + "/members/" + deputy).with(caller(deputy))).andExpect(status().isConflict());
        mvc.perform(delete(path + "/members/" + secretary).with(caller(deputy))).andExpect(status().isNoContent());
        mvc.perform(delete(path + "/members/" + member).with(caller(deputy))).andExpect(status().isNoContent());
        mvc.perform(post(path + "/leave").with(caller(deputy))).andExpect(status().isNoContent());
        mvc.perform(delete(path + "/members/" + otherDeputy).with(caller(owner))).andExpect(status().isNoContent());
    }

    @Test
    void deputyManagesInvitationsWhileSecretaryCannot() throws Exception {
        members.changeRole(team, owner, member, TeamRole.SECRETARY);
        mvc.perform(post(path + "/invite-code").with(caller(member))).andExpect(status().isForbidden());
        members.changeRole(team, owner, member, TeamRole.DEPUTY);
        mvc.perform(post(path + "/invite-code").with(caller(member))).andExpect(status().is2xxSuccessful());
    }

    @Test
    void simultaneousTransfersLeaveOneOwner() throws Exception {
        UUID third = UUID.randomUUID();
        addMember(third);
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> transferAt(start, member));
            var second = pool.submit(() -> transferAt(start, third));
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("MEMBER", "FORBIDDEN");
        }
        var currentOwner = teams.detail(owner, team).ownerId();
        assertThat(db.queryForList("SELECT user_id FROM team_members WHERE team_id=? AND role='OWNER'",
                String.class, team.toString())).containsExactly(currentOwner.toString());
        assertThat(currentOwner).isIn(member, third);
    }

    private String transferAt(CyclicBarrier start, UUID next) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try { return members.transfer(team, owner, next).myRole(); }
        catch (BusinessException ex) { return ex.getErrorCode().name(); }
    }
}
