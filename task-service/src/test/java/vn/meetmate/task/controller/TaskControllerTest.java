package vn.meetmate.task.controller;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.BusinessRole;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.HistoryKind;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.config.SecurityConfig;
import vn.meetmate.task.config.SecurityProperties;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.request.TransitionRequest;
import vn.meetmate.task.dto.request.UpdateTaskRequest;
import vn.meetmate.task.dto.response.PersonRef;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.dto.response.TaskPageResponse;
import vn.meetmate.task.dto.response.TaskPermissions;
import vn.meetmate.task.dto.response.TaskSummaryResponse;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.repository.TaskSearch;
import vn.meetmate.task.service.TaskQueryService;
import vn.meetmate.task.service.TaskService;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DUY-21 đến DUY-25: hình JSON, kiểm dữ liệu và mã lỗi của API công việc. */
@WebMvcTest(TaskController.class)
@Import({SecurityConfig.class, TaskControllerTest.Config.class})
class TaskControllerTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TASK = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
    private static final Actor ACTOR = new Actor(MINH, BusinessRole.USER, "minh@meetmate.local");
    private static final Instant AT = Instant.parse("2026-12-15T05:00:00Z");
    private static final String BODY = "{\"teamId\":\"" + TEAM + "\",\"title\":\"Chuẩn bị slide demo\"}";
    private static final TaskDetailResponse DETAIL = new TaskDetailResponse(TASK, TEAM, "Nhóm đồ án", "Chuẩn bị slide demo",
            TaskStatus.OPEN, Priority.MEDIUM, null, null, false, null, null, false, AT, 0, null,
            new PersonRef(MINH, "Minh", null), AT, null, new TaskPermissions(true, false, true, false));

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TaskService taskService;

    @MockitoBean
    private TaskQueryService queries;

    @Test
    void createReturns201AndReplayReturns200() throws Exception {
        when(taskService.create(eq(ACTOR), any(CreateTaskRequest.class), eq("key-1")))
                .thenReturn(new TaskService.CreateResult(DETAIL, true));
        when(taskService.create(eq(ACTOR), any(CreateTaskRequest.class), eq("key-2")))
                .thenReturn(new TaskService.CreateResult(DETAIL, false));

        mvc.perform(post("/api/v1/tasks").with(user()).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.taskId").value(TASK.toString()))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.aiExtracted").value(false))
                .andExpect(jsonPath("$.createdBy.displayName").value("Minh"))
                .andExpect(jsonPath("$.assignee").doesNotExist())
                .andExpect(jsonPath("$.permissions.canEdit").value(true))
                .andExpect(jsonPath("$.version").value(0));
        mvc.perform(post("/api/v1/tasks").with(user()).header("Idempotency-Key", "key-2")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void invalidBodyAndBusinessErrors() throws Exception {
        mvc.perform(post("/api/v1/tasks").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"teamId\":\"" + TEAM + "\",\"title\":\"ab\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("title"));
        mvc.perform(post("/api/v1/tasks").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"teamId\":\"" + TEAM + "\",\"title\":\"Việc mới\",\"priority\":\"URGENT\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(taskService);

        when(taskService.create(eq(ACTOR), any(CreateTaskRequest.class), any())).thenThrow(
                new BusinessException(ErrorCode.ASSIGNEE_NOT_TEAM_MEMBER, "Assignee is not a team member"));
        mvc.perform(post("/api/v1/tasks").with(user()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ASSIGNEE_NOT_TEAM_MEMBER"));
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(post("/api/v1/tasks").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }


    // DUY-24

    @Test
    @SuppressWarnings("unchecked")
    void teamListKeepsSortValuesAndValidatesPaging() throws Exception {
        TaskPageResponse page = new TaskPageResponse(List.of(new TaskSummaryResponse(TASK, TEAM, "Nhóm đồ án",
                "Chuẩn bị slide demo", TaskStatus.OPEN, Priority.HIGH, null, AT, true, null, null, false, AT, 1)),
                new TaskPageResponse.PageMeta(20, 0, 1, 1));
        when(queries.listTeam(eq(ACTOR), any(), any(), eq(0), eq(20))).thenReturn(page);

        mvc.perform(get("/api/v1/tasks").with(user()).param("teamId", TEAM.toString())
                        .param("status", "OPEN").param("status", "IN_PROGRESS").param("unassigned", "true")
                        .param("due", "OVERDUE").param("sort", "priority,desc").param("sort", "dueAt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].taskId").value(TASK.toString()))
                .andExpect(jsonPath("$.content[0].overdue").value(true))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.page.totalPages").value(1));

        ArgumentCaptor<TaskQueryService.TeamFilter> filter = ArgumentCaptor.forClass(TaskQueryService.TeamFilter.class);
        ArgumentCaptor<List<String>> sort = ArgumentCaptor.forClass(List.class);
        verify(queries).listTeam(eq(ACTOR), filter.capture(), sort.capture(), eq(0), eq(20));
        assertThat(sort.getValue()).containsExactly("priority,desc", "dueAt");
        assertThat(filter.getValue().statuses()).containsExactly(TaskStatus.OPEN, TaskStatus.IN_PROGRESS);
        assertThat(filter.getValue().unassigned()).isTrue();
        assertThat(filter.getValue().due()).isEqualTo(TaskSearch.Due.OVERDUE);

        for (String[] bad : List.of(new String[]{"size", "101"}, new String[]{"page", "-1"},
                new String[]{"due", "TOMORROW"}, new String[]{"status", "DRAFT"})) {
            mvc.perform(get("/api/v1/tasks").with(user()).param("teamId", TEAM.toString()).param(bad[0], bad[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        mvc.perform(get("/api/v1/tasks").with(user())).andExpect(status().isBadRequest());
    }

    @Test
    void myTasksUseDefaults() throws Exception {
        when(queries.listMine(ACTOR, null, null, null, 0, 20)).thenReturn(new TaskPageResponse(List.of(),
                new TaskPageResponse.PageMeta(20, 0, 0, 0)));

        mvc.perform(get("/api/v1/tasks/me").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page.size").value(20));
    }

    // DUY-25

    @Test
    void detailAndHistory() throws Exception {
        when(queries.get(ACTOR, TASK)).thenReturn(DETAIL);
        when(queries.history(ACTOR, TASK)).thenReturn(List.of(new TaskHistoryResponse(UUID.randomUUID(),
                HistoryKind.NOTE, null, null, null, "Đã xong 50%", new PersonRef(MINH, "Minh", null), AT)));

        mvc.perform(get("/api/v1/tasks/{id}", TASK).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").doesNotExist())
                .andExpect(jsonPath("$.teamName").value("Nhóm đồ án"));
        mvc.perform(get("/api/v1/tasks/{id}/history", TASK).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].kind").value("NOTE"))
                .andExpect(jsonPath("$[0].note").value("Đã xong 50%"))
                .andExpect(jsonPath("$[0].changedBy.displayName").value("Minh"));
        mvc.perform(get("/api/v1/tasks/{id}", "not-a-uuid").with(user())).andExpect(status().isBadRequest());
    }

    // DUY-22

    @Test
    void patchDistinguishesNullFromAbsent() throws Exception {
        when(taskService.update(eq(ACTOR), eq(TASK), any())).thenReturn(DETAIL);

        mvc.perform(patch("/api/v1/tasks/{id}", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":3,\"assigneeId\":null,\"priority\":\"HIGH\"}"))
                .andExpect(status().isOk());
        ArgumentCaptor<UpdateTaskRequest> request = ArgumentCaptor.forClass(UpdateTaskRequest.class);
        verify(taskService).update(eq(ACTOR), eq(TASK), request.capture());
        assertThat(request.getValue().isAssigneeIdSet()).isTrue();
        assertThat(request.getValue().isDueAtSet()).isFalse();
        assertThat(request.getValue().getVersion()).isEqualTo(3L);

        for (String body : List.of("{\"priority\":\"HIGH\"}", "{\"version\":3,\"title\":null}",
                "{\"version\":3,\"title\":\"ab\"}", "{\"version\":3,\"priority\":null}")) {
            mvc.perform(patch("/api/v1/tasks/{id}", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
    }

    // DUY-23

    @Test
    void transitionsMapToServiceAndConflictsCarryCurrentStatus() throws Exception {
        when(taskService.transition(eq(ACTOR), eq(TASK), any(), any())).thenReturn(DETAIL);
        for (String[] route : List.of(new String[]{"start", "START"}, new String[]{"complete", "COMPLETE"},
                new String[]{"reopen", "REOPEN"}, new String[]{"cancel", "CANCEL"})) {
            mvc.perform(post("/api/v1/tasks/{id}/" + route[0], TASK).with(user())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":3,\"reason\":\"Lý do\"}"))
                    .andExpect(status().isOk());
            verify(taskService).transition(eq(ACTOR), eq(TASK), eq(TaskService.Transition.valueOf(route[1])),
                    eq(new TransitionRequest(3L, "Lý do")));
        }

        when(taskService.transition(eq(ACTOR), eq(TASK), eq(TaskService.Transition.COMPLETE),
                eq(new TransitionRequest(4L, null)))).thenThrow(new BusinessException(ErrorCode.INVALID_TRANSITION,
                "Transition is not allowed", Map.of("currentStatus", "OPEN")));
        mvc.perform(post("/api/v1/tasks/{id}/complete", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":4}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSITION"))
                .andExpect(jsonPath("$.currentStatus").value("OPEN"));
        mvc.perform(post("/api/v1/tasks/{id}/start", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"thiếu version\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/tasks/{id}/cancel", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":3,\"reason\":\"" + "a".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void notesReturn201AndRejectBlankNotes() throws Exception {
        when(taskService.addNote(eq(ACTOR), eq(TASK), any())).thenReturn(new TaskHistoryResponse(UUID.randomUUID(),
                HistoryKind.NOTE, null, null, null, "Đã xong 50%", new PersonRef(MINH, "Minh", null), AT));

        mvc.perform(post("/api/v1/tasks/{id}/notes", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"Đã xong 50%\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("NOTE"));
        for (String body : List.of("{\"note\":\" \"}", "{\"note\":\"" + "a".repeat(1001) + "\"}")) {
            mvc.perform(post("/api/v1/tasks/{id}/notes", TASK).with(user()).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
