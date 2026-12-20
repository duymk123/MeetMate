package vn.meetmate.task.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.BusinessRole;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.ServiceCaller;
import vn.meetmate.task.common.StatsPeriod;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.config.SecurityConfig;
import vn.meetmate.task.config.SecurityProperties;
import vn.meetmate.task.dto.response.ExtractionTaskResponse;
import vn.meetmate.task.dto.response.PersonRef;
import vn.meetmate.task.dto.response.TaskStatsResponse;
import vn.meetmate.task.dto.response.TaskSummaryResponse;
import vn.meetmate.task.service.TaskQueryService;
import vn.meetmate.task.service.TaskStatsService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** NEN-TASK-02, DUY-35: quyền gọi và hình JSON của /internal/tasks và /admin/tasks/stats. */
@WebMvcTest({InternalTaskController.class, AdminTaskController.class})
@Import({SecurityConfig.class, InternalAndAdminControllerTest.Config.class})
class InternalAndAdminControllerTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TASK = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
    private static final Instant AT = Instant.parse("2026-12-15T05:00:00Z");

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private TaskQueryService queries;
    @MockitoBean
    private TaskStatsService stats;

    @Test
    void meetingServiceReadsTasksOfAMeeting() throws Exception {
        when(queries.meetingTasks(MEETING)).thenReturn(List.of(new TaskSummaryResponse(TASK, TEAM, "Nhóm đồ án",
                "Hoàn thiện màn hình biên bản", TaskStatus.IN_PROGRESS, Priority.HIGH, new PersonRef(MINH, "Minh", null),
                AT, false, MEETING, "Họp sprint 3", true, AT, 3)));

        mvc.perform(get("/internal/tasks").param("meetingId", MEETING.toString()).with(service("SVC_MEETING")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].taskId").value(TASK.toString()))
                .andExpect(jsonPath("$[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[0].assignee.displayName").value("Minh"))
                .andExpect(jsonPath("$[0].dueAt").value("2026-12-15T05:00:00Z"))
                .andExpect(jsonPath("$[0].aiExtracted").value(true));
    }

    @Test
    void meetingWithoutTasksReturnsEmptyArray() throws Exception {
        UUID other = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbc");
        when(queries.meetingTasks(other)).thenReturn(List.of());

        mvc.perform(get("/internal/tasks").param("meetingId", other.toString()).with(service("SVC_MEETING")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/internal/tasks").with(service("SVC_MEETING")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void aiGetsOnlyTitlesAndStatuses() throws Exception {
        when(queries.extractionTasks(MEETING)).thenReturn(
                List.of(new ExtractionTaskResponse("Việc đã loại", TaskStatus.REJECTED)));
        mvc.perform(get("/internal/tasks").param("meetingId", MEETING.toString()).with(service("SVC_AI")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Việc đã loại"))
                .andExpect(jsonPath("$[0].status").value("REJECTED"))
                .andExpect(jsonPath("$[0].*").value(org.hamcrest.Matchers.hasSize(2)));
    }

    @Test
    void otherCallersCannotReadInternalTasks() throws Exception {
        mvc.perform(get("/internal/tasks").param("meetingId", MEETING.toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/tasks").param("meetingId", MEETING.toString()).with(service("SVC_TEAM")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/tasks").param("meetingId", MEETING.toString()).with(user(BusinessRole.USER)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(queries);
    }

    @Test
    void adminReadsStatsWithDefaultPeriod() throws Exception {
        when(stats.stats(StatsPeriod.DAYS_30)).thenReturn(new TaskStatsResponse(StatsPeriod.DAYS_30, 12, 5, 4, 1, 0.25));

        mvc.perform(get("/api/v1/admin/tasks/stats").with(user(BusinessRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("30d"))
                .andExpect(jsonPath("$.tasksCreated").value(12))
                .andExpect(jsonPath("$.tasksFromAi").value(5))
                .andExpect(jsonPath("$.suggestionsAccepted").value(4))
                .andExpect(jsonPath("$.suggestionsRejected").value(1))
                .andExpect(jsonPath("$.completionRate").value(0.25));
    }

    @Test
    void statsNeedAdminAndAKnownPeriod() throws Exception {
        mvc.perform(get("/api/v1/admin/tasks/stats").with(user(BusinessRole.USER)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/tasks/stats").param("period", "1y").with(user(BusinessRole.ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(stats);
    }

    private static RequestPostProcessor service(String role) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new ServiceCaller("meetmate-" + role.substring(4).toLowerCase() + "-service"), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private static RequestPostProcessor user(BusinessRole role) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(
                new Actor(MINH, role, "minh@meetmate.local"), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name()))));
    }
}
