package vn.meetmate.team.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.*;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.entity.InvitationStatus;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.OutboxPublisher;
import vn.meetmate.team.repository.OutboxEventRepository;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:invites;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.team.member-limit=3", "meetmate.team.invitation-expiry-delay-ms=3600000"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TeamInvitationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired TeamService teams;
    @Autowired InvitationService service;
    @Autowired JoinTeamService joins;
    @Autowired ObjectMapper json;
    @Autowired OutboxEventRepository events;
    @MockitoBean MemberDirectory directory;
    @MockitoBean OutboxPublisher publisher;
    UUID owner;
    UUID team;
    String path;

    @BeforeAll
    void schema() throws Exception {
        // Giữ các khóa UNIQUE và CHECK của migration; H2 dùng cú pháp cột tính toán riêng.
        String ddl = new ClassPathResource("db/migration/V1__init.sql").getContentAsString(StandardCharsets.UTF_8);
        for (String sql : ddl.replaceAll("(?m)--[^\\r\\n]*", "").split(";")) {
            if (sql.isBlank()) continue;
            db.execute(sql.replace(" STORED", "").replace(" COLLATE utf8mb4_bin", "").replaceAll("ENGINE=InnoDB.*", ""));
        }
    }

    @BeforeEach
    void newGroup() {
        owner = UUID.randomUUID();
        team = teams.create(owner, null, new CreateTeamRequest("Nhóm thử", null, null)).team().teamId();
        path = "/api/v1/teams/" + team;
        when(directory.profiles(Set.of(owner))).thenReturn(Map.of(owner,
                new MemberDirectory.Profile(owner, "nam@example.com", "Nam")));
    }

    private RequestPostProcessor caller(UUID id) {
        return caller(new Actor(id, BusinessRole.USER, null));
    }

    private RequestPostProcessor caller(Actor actor) {
        return authentication(new UsernamePasswordAuthenticationToken(actor,
                null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private Actor invitee() {
        UUID id = UUID.randomUUID();
        String email = id + "@example.com";
        when(directory.profiles(Set.of(id))).thenReturn(Map.of(id, new MemberDirectory.Profile(id, email, "Hà")));
        return new Actor(id, BusinessRole.USER, email.toUpperCase(Locale.ROOT));
    }

    private UUID invite(Actor guest) {
        return service.invite(team, owner, List.of(guest.email())).results().getFirst().invitation().invitationId();
    }

    private List<JsonNode> joinedEvents() {
        return events.findAll().stream().filter(e -> team.equals(e.getAggregateId()) && "team.member-joined".equals(e.getEventType()))
                .map(e -> {
                    try { return json.readTree(e.getPayload()); }
                    catch (java.io.IOException ex) { throw new AssertionError(ex); }
                }).toList();
    }

    @Test
    void verifiedRecipientSeesAndAcceptsExactlyOnce() throws Exception {
        Actor guest = invitee();
        UUID id = invite(guest);
        String url = "/api/v1/team-invitations/" + id;
        mvc.perform(get("/api/v1/team-invitations/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/team-invitations/me").with(caller(guest.userId())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/team-invitations/me").with(caller(guest))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].invitationId").value(id.toString())).andExpect(jsonPath("$[0].invitedByName").value("Nam"));
        mvc.perform(post(url + "/accept").with(caller(guest.userId()))).andExpect(status().isNotFound());
        mvc.perform(post(url + "/decline").with(caller(invitee()))).andExpect(status().isNotFound());
        mvc.perform(post(url + "/accept").with(caller(guest))).andExpect(status().isOk())
                .andExpect(jsonPath("$.memberCount").value(2)).andExpect(jsonPath("$.myRole").value("MEMBER"));
        mvc.perform(post(url + "/accept").with(caller(guest))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_TEAM_MEMBER"));
        assertThat(joins.incoming(guest)).isEmpty();
        assertThat(db.queryForMap("SELECT status, accepted_user_id FROM team_invitations WHERE id=?", id.toString()))
                .containsEntry("STATUS", "ACCEPTED").containsEntry("ACCEPTED_USER_ID", guest.userId().toString());
        assertThat(joinedEvents()).singleElement().satisfies(e -> {
            assertThat(e.get("joinedVia").asText()).isEqualTo("INVITATION");
            assertThat(e.get("invitationId").asText()).isEqualTo(id.toString());
            assertThat(e.get("ownerId").asText()).isEqualTo(owner.toString());
            assertThat(e.get("userId").asText()).isEqualTo(guest.userId().toString());
            assertThat(e.get("displayName").asText()).isEqualTo("Hà");
        });
    }

    @Test
    void declineAndRevocationDoNotGrantMembership() throws Exception {
        Actor guest = invitee();
        UUID id = invite(guest);
        mvc.perform(post("/api/v1/team-invitations/" + id + "/decline").with(caller(guest))).andExpect(status().isNoContent());
        assertThat(service.list(team, owner, InvitationStatus.DECLINED)).hasSize(1);
        UUID next = invite(guest);
        service.revoke(team, owner, next);
        mvc.perform(post("/api/v1/team-invitations/" + next + "/accept").with(caller(guest)))
                .andExpect(status().isGone()).andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));
        UUID expired = invite(guest);
        db.update("UPDATE team_invitations SET expires_at = DATE '2020-01-01' WHERE id = ?", expired.toString());
        assertThat(joins.incoming(guest)).isEmpty();
        mvc.perform(post("/api/v1/team-invitations/" + expired + "/decline").with(caller(guest))).andExpect(status().isGone());
        assertThat(teams.list(guest.userId())).isEmpty();
        assertThat(joinedEvents()).isEmpty();
    }

    @Test
    void joiningWithCodeFillsOneSeatAndClosesMatchingEmailInvite() throws Exception {
        Actor guest = invitee();
        invite(guest);
        var old = service.generateCode(team, owner);
        var code = service.generateCode(team, owner);
        mvc.perform(post("/api/v1/teams/join").with(caller(guest)).contentType(APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("code", old.code())))).andExpect(status().isGone());
        mvc.perform(post("/api/v1/teams/join").with(caller(guest)).contentType(APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("code", code.code())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.teamId").value(team.toString())).andExpect(jsonPath("$.myRole").value("MEMBER"));
        assertThat(joins.incoming(guest)).isEmpty();
        assertThat(joinedEvents()).singleElement().satisfies(e -> {
            assertThat(e.get("joinedVia").asText()).isEqualTo("INVITE_CODE");
            assertThat(e.get("invitationId").isNull()).isTrue();
        });

        var start = new CyclicBarrier(2);
        var contenders = new ArrayBlockingQueue<Actor>(2);
        contenders.add(invitee());
        contenders.add(invitee());
        Callable<String> tryJoin = () -> {
            Actor other = contenders.remove();
            start.await(5, TimeUnit.SECONDS);
            try { joins.joinByCode(other, code.code()); return "MEMBER"; }
            catch (BusinessException ex) { return ex.getErrorCode().name(); }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(tryJoin);
            var b = pool.submit(tryJoin);
            assertThat(List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("MEMBER", "TEAM_MEMBER_LIMIT_REACHED");
        }
        assertThat(joinedEvents()).hasSize(2);
    }

    @Test
    void tooManyUnknownCodesReturnsWaitTimeForOnlyThatAccount() throws Exception {
        Actor guest = invitee();
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> joins.joinByCode(guest, "00000000")).isInstanceOfSatisfying(BusinessException.class,
                    ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVITATION_NOT_FOUND));
        }
        mvc.perform(post("/api/v1/teams/join").with(caller(guest)).contentType(APPLICATION_JSON)
                .content("{\"code\":\"00000000\"}")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED")).andExpect(jsonPath("$.retryAfterSeconds").isNumber());
        mvc.perform(post("/api/v1/teams/join").with(caller(invitee())).contentType(APPLICATION_JSON)
                .content("{\"code\":\"00000000\"}")).andExpect(status().isNotFound());
    }

    @Test
    void batchAndResendPublishOncePerInvitationAndRevokePreventsResend() throws Exception {
        var response = mvc.perform(post(path + "/invitations").with(caller(owner)).contentType(APPLICATION_JSON)
                        .content("{\"emails\":[\"HA@example.com\",\"ha@example.com\",\"nam@example.com\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.results[0].outcome").value("INVITED"))
                .andExpect(jsonPath("$.results[1].outcome").value("DUPLICATE"))
                .andExpect(jsonPath("$.results[2].outcome").value("ALREADY_MEMBER")).andReturn();
        JsonNode row = json.readTree(response.getResponse().getContentAsByteArray()).at("/results/0/invitation");
        String id = row.get("invitationId").asText();
        assertThat(service.invite(team, owner, List.of("ha@example.com")).results().getFirst().outcome().name())
                .isEqualTo("ALREADY_INVITED");
        db.update("UPDATE team_invitations SET expires_at = DATE '2020-01-01' WHERE id = ?", id);
        mvc.perform(get(path + "/invitations?status=EXPIRED").with(caller(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].invitationId").value(id));
        mvc.perform(post(path + "/invitations/" + id + "/resend").with(caller(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        var sent = events.findAll().stream().filter(e -> team.equals(e.getAggregateId())).toList();
        assertThat(sent).hasSize(2);
        Set<Boolean> resends = new HashSet<>();
        for (var event : sent) {
            JsonNode body = json.readTree(event.getPayload());
            assertThat(body.get("eventType").asText()).isEqualTo("team.member-invited");
            assertThat(body.get("teamId").asText()).isEqualTo(team.toString());
            assertThat(body.get("invitationId").asText()).isEqualTo(id);
            assertThat(body.get("email").asText()).isEqualTo("ha@example.com");
            assertThat(body.get("invitedByName").asText()).isEqualTo("Nam");
            assertThat(Instant.parse(body.get("expiresAt").asText()))
                    .isEqualTo(Instant.parse(body.get("occurredAt").asText()).plus(Duration.ofDays(7)));
            resends.add(body.get("resend").asBoolean());
        }
        assertThat(resends).containsExactlyInAnyOrder(false, true);
        mvc.perform(post(path + "/invitations/" + id + "/revoke").with(caller(owner))).andExpect(status().isNoContent());
        mvc.perform(post(path + "/invitations/" + id + "/resend").with(caller(owner)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void validationAndPermissions() throws Exception {
        mvc.perform(get(path + "/invitations")).andExpect(status().isUnauthorized());
        mvc.perform(post(path + "/invitations").with(caller(owner)).contentType(APPLICATION_JSON)
                        .content("{\"emails\":[\"valid@example.com\",\"invalid\"]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors[0].field").value("emails[1]"));
        UUID outsider = UUID.randomUUID();
        mvc.perform(post(path + "/invite-code").with(caller(outsider))).andExpect(status().isNotFound());
        db.update("""
                INSERT INTO team_members (id,team_id,user_id,role,joined_via,joined_at)
                VALUES (?, ?, ?, 'MEMBER','INVITATION',CURRENT_TIMESTAMP)
                """, UUID.randomUUID().toString(), team.toString(), outsider.toString());
        mvc.perform(get(path + "/invitations").with(caller(outsider))).andExpect(status().isForbidden());
        mvc.perform(delete(path + "/invite-code").with(caller(outsider))).andExpect(status().isForbidden());
        verifyNoInteractions(directory);
    }

    @Test
    void rollsBackWholeBatchAndOutboxAndSerializesLastSeat() throws Exception {
        assertThatThrownBy(() -> service.invite(team, owner, List.of("a@example.com", "b@example.com", "c@example.com")))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TEAM_MEMBER_LIMIT_REACHED));
        assertThat(service.list(team, owner, null)).isEmpty();
        assertThat(events.findAll()).noneMatch(e -> team.equals(e.getAggregateId()));
        service.invite(team, owner, List.of("first@example.com"));
        var start = new CyclicBarrier(2);
        Callable<String> submit = () -> {
            start.await(5, TimeUnit.SECONDS);
            try {
                service.invite(team, owner, List.of(UUID.randomUUID() + "@example.com"));
                return "INVITED";
            } catch (BusinessException ex) {
                return ex.getErrorCode().name();
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("INVITED", "TEAM_MEMBER_LIMIT_REACHED");
        }
        assertThat(service.list(team, owner, InvitationStatus.PENDING)).hasSize(2);
    }

    @Test
    void newCodeReplacesPreviousAndDisableLeavesNoActiveCode() throws Exception {
        String first = service.generateCode(team, owner).code();
        mvc.perform(post(path + "/invite-code").with(caller(owner))).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.matchesPattern("[A-HJ-NP-Z2-9]{8}")))
                .andExpect(jsonPath("$.expiresAt").isString());
        assertThat(db.queryForObject("SELECT status FROM team_invite_codes WHERE code = ?", String.class, first))
                .isEqualTo("REPLACED");
        mvc.perform(delete(path + "/invite-code").with(caller(owner))).andExpect(status().isNoContent());
        assertThat(db.queryForList("SELECT status FROM team_invite_codes WHERE team_id = ?", String.class, team.toString()))
                .containsExactlyInAnyOrder("REPLACED", "DISABLED");
    }
}
