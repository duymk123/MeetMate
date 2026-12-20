package vn.meetmate.task.controller;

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
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.BusinessRole;
import vn.meetmate.task.common.ErrorCode;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.config.SecurityConfig;
import vn.meetmate.task.config.SecurityProperties;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.response.PersonRef;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskPermissions;
import vn.meetmate.task.exception.BusinessException;
import vn.meetmate.task.service.TaskService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DUY-21: hình JSON và mã lỗi của POST /api/v1/tasks. */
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

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
