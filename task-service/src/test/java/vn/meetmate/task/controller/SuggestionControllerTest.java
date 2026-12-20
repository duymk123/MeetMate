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
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.config.SecurityConfig;
import vn.meetmate.task.config.SecurityProperties;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse;
import vn.meetmate.task.dto.response.SuggestionListResponse;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskPermissions;
import vn.meetmate.task.dto.response.TaskSourceResponse;
import vn.meetmate.task.service.SuggestionService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DUY-20: hình JSON và kiểm dữ liệu của API việc gợi ý. */
@WebMvcTest(SuggestionController.class)
@Import({SecurityConfig.class, SuggestionControllerTest.Config.class})
class SuggestionControllerTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID TASK = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
    private static final UUID SEGMENT = UUID.fromString("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee2");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final Instant AT = Instant.parse("2026-12-15T04:04:05Z");
    private static final TaskDetailResponse DETAIL = new TaskDetailResponse(TASK, TEAM, "Nhóm đồ án",
            "Hoàn thiện màn hình biên bản", TaskStatus.SUGGESTED, Priority.HIGH, null, null, false, MEETING,
            "Họp sprint 3", true, AT, 0, null, null, AT,
            new TaskSourceResponse(MEETING, "Họp sprint 3", AT, List.of(SEGMENT), "Minh làm nốt màn hình", "Lan",
                    2_100_000L, new BigDecimal("0.860"), "Minh", "trước thứ Năm"),
            new TaskPermissions(false, false, false, true));

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SuggestionService suggestions;

    @Test
    void listReturnsPendingCountAndSource() throws Exception {
        when(suggestions.list(ACTOR, MEETING, null, false)).thenReturn(new SuggestionListResponse(1, List.of(DETAIL)));

        mvc.perform(get("/api/v1/tasks/suggestions").param("meetingId", MEETING.toString()).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(1))
                .andExpect(jsonPath("$.items[0].status").value("SUGGESTED"))
                .andExpect(jsonPath("$.items[0].aiExtracted").value(true))
                .andExpect(jsonPath("$.items[0].createdBy").doesNotExist())
                .andExpect(jsonPath("$.items[0].source.segmentIds[0]").value(SEGMENT.toString()))
                .andExpect(jsonPath("$.items[0].source.confidence").value(0.86))
                .andExpect(jsonPath("$.items[0].source.originalDueText").value("trước thứ Năm"))
                .andExpect(jsonPath("$.items[0].permissions.canReview").value(true));
    }

    @Test
    void reviewParsesEditsAndReturnsResults() throws Exception {
        when(suggestions.review(eq(ACTOR), any())).thenReturn(new ReviewSuggestionsResponse(List.of(
                new ReviewSuggestionsResponse.Result(TASK, ReviewSuggestionsResponse.Outcome.FAILED,
                        "ASSIGNEE_NOT_TEAM_MEMBER", DETAIL))));

        mvc.perform(post("/api/v1/tasks/suggestions/review").with(user()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decisions\":[{\"taskId\":\"" + TASK + "\",\"action\":\"ACCEPT\",\"version\":0,"
                                + "\"edits\":{\"assigneeId\":null,\"priority\":\"LOW\"}}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.results[0].errorCode").value("ASSIGNEE_NOT_TEAM_MEMBER"))
                .andExpect(jsonPath("$.results[0].task.taskId").value(TASK.toString()));

        ArgumentCaptor<ReviewSuggestionsRequest> request = ArgumentCaptor.forClass(ReviewSuggestionsRequest.class);
        verify(suggestions).review(eq(ACTOR), request.capture());
        var edits = request.getValue().decisions().getFirst().edits();
        assertThat(edits.isAssigneeIdSet()).isTrue();
        assertThat(edits.isTitleSet()).isFalse();
        assertThat(edits.getPriority()).isEqualTo(Priority.LOW);
    }

    @Test
    void invalidReviewRequestsAreRejected() throws Exception {
        String tooMany = "{\"decisions\":[" + String.join(",", java.util.Collections.nCopies(31,
                "{\"taskId\":\"" + TASK + "\",\"action\":\"REJECT\",\"version\":0}")) + "]}";
        for (String body : List.of("{\"decisions\":[]}", tooMany,
                "{\"decisions\":[{\"taskId\":\"" + TASK + "\",\"action\":\"ACCEPT\"}]}",
                "{\"decisions\":[{\"taskId\":\"" + TASK + "\",\"action\":\"ACCEPT\",\"version\":0,"
                        + "\"edits\":{\"title\":null}}]}",
                "{\"decisions\":[{\"taskId\":\"" + TASK + "\",\"action\":\"ACCEPT\",\"version\":0,"
                        + "\"edits\":{\"title\":\"ab\"}}]}")) {
            mvc.perform(post("/api/v1/tasks/suggestions/review").with(user())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(suggestions);
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
