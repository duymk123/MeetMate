package vn.meetmate.meeting.controller;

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
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MinutesSource;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.dto.response.MinutesContentResponse;
import vn.meetmate.meeting.dto.response.MinutesVersionResponse;
import vn.meetmate.meeting.dto.response.MinutesVersionSummaryResponse;
import vn.meetmate.meeting.dto.response.MinutesViewResponse;
import vn.meetmate.meeting.dto.response.ProcessingStateResponse;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.MinutesService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DUY-15, DUY-16, DUY-17: hình JSON và mã lỗi của API biên bản (meeting-service-openapi.yaml, tag Minutes). */
@WebMvcTest(MinutesController.class)
@Import({SecurityConfig.class, MinutesControllerTest.Config.class})
class MinutesControllerTest {
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID SEGMENT = UUID.fromString("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeee1");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final Instant AT = Instant.parse("2026-12-15T04:03:10Z");
    private static final MinutesContent CONTENT = new MinutesContent("Tổng quan",
            List.of(new MinutesContent.Topic("Demo", List.of(new MinutesContent.Item("Ý chính", List.of(SEGMENT))),
                    List.of(SEGMENT))),
            List.of(new MinutesContent.Item("Demo thứ Sáu", List.of(SEGMENT))),
            List.of(new MinutesContent.OpenIssue("Chưa chọn máy GPU", List.of())));
    private static final MinutesVersionResponse VERSION = new MinutesVersionResponse(1, MinutesSource.AI, null, AT,
            false, MinutesContentResponse.of(CONTENT, List.of()), true);
    private static final MinutesViewResponse VIEW = new MinutesViewResponse(MEETING, MinutesStatus.DRAFT, VERSION, 1,
            null, null, null, true, 5, true, new ProcessingStateResponse(ProcessingStatus.COMPLETED, null, AT));

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MinutesService minutesService;

    @Test
    void viewReturnsMinutesView() throws Exception {
        when(minutesService.view(ACTOR, MEETING)).thenReturn(VIEW);

        mvc.perform(get("/api/v1/meetings/{id}/minutes", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingId").value(MEETING.toString()))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.minutes.versionNumber").value(1))
                .andExpect(jsonPath("$.minutes.source").value("AI"))
                .andExpect(jsonPath("$.minutes.aiGenerated").value(true))
                .andExpect(jsonPath("$.minutes.content.overview").value("Tổng quan"))
                .andExpect(jsonPath("$.minutes.content.topics[0].points[0].evidence[0]").value(SEGMENT.toString()))
                .andExpect(jsonPath("$.minutes.content.openIssues[0].mentionedUserIds").isEmpty())
                .andExpect(jsonPath("$.minutes.content.actionItemIds").isArray())
                .andExpect(jsonPath("$.latestVersionNumber").value(1))
                .andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.regenerateRemaining").value(5))
                .andExpect(jsonPath("$.transcriptAvailable").value(true))
                .andExpect(jsonPath("$.processing.status").value("COMPLETED"));
    }

    @Test
    void expiredMinutesAre410() throws Exception {
        when(minutesService.view(ACTOR, MEETING))
                .thenThrow(new BusinessException(ErrorCode.MINUTES_EXPIRED, "Minutes have expired"));

        mvc.perform(get("/api/v1/meetings/{id}/minutes", MEETING).with(user()))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("MINUTES_EXPIRED"));
    }

    @Test
    void versionsAndOneVersion() throws Exception {
        when(minutesService.versions(ACTOR, MEETING)).thenReturn(List.of(
                new MinutesVersionSummaryResponse(1, MinutesSource.AI, null, AT, true)));
        when(minutesService.version(ACTOR, MEETING, 1)).thenReturn(VERSION);

        mvc.perform(get("/api/v1/meetings/{id}/minutes/versions", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].versionNumber").value(1))
                .andExpect(jsonPath("$[0].published").value(true));
        mvc.perform(get("/api/v1/meetings/{id}/minutes/versions/{n}", MEETING, 1).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.decisions[0].text").value("Demo thứ Sáu"));
        mvc.perform(get("/api/v1/meetings/{id}/minutes/versions/{n}", MEETING, 0).with(user()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void saveSendsBaseAndContent() throws Exception {
        when(minutesService.save(eq(ACTOR), eq(MEETING), eq(1), any())).thenReturn(VIEW);

        mvc.perform(put("/api/v1/meetings/{id}/minutes", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"baseVersionNumber":1,"content":{"overview":"Tổng quan","topics":[],
                                 "decisions":[{"text":"Chốt","evidence":[]}],"openIssues":[],
                                 "actionItemIds":["99999999-9999-4999-8999-999999999999"]}}"""))
                .andExpect(status().isOk());
        verify(minutesService).save(eq(ACTOR), eq(MEETING), eq(1), any(MinutesContent.class));
    }

    @Test
    void saveRejectsContentOverLimits() throws Exception {
        for (String body : new String[]{
                "{\"baseVersionNumber\":1}",
                "{\"baseVersionNumber\":1,\"content\":{\"overview\":\"" + "a".repeat(1001)
                        + "\",\"topics\":[],\"decisions\":[],\"openIssues\":[]}}",
                "{\"baseVersionNumber\":1,\"content\":{\"overview\":\"x\",\"topics\":[{\"points\":[]}],"
                        + "\"decisions\":[],\"openIssues\":[]}}",
                "{\"baseVersionNumber\":0,\"content\":{\"overview\":\"x\",\"topics\":[],\"decisions\":[],"
                        + "\"openIssues\":[]}}"}) {
            mvc.perform(put("/api/v1/meetings/{id}/minutes", MEETING).with(user())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(minutesService);
    }

    @Test
    void concurrentSaveIs409() throws Exception {
        when(minutesService.save(eq(ACTOR), eq(MEETING), eq(1), any()))
                .thenThrow(new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Minutes have a newer version"));

        mvc.perform(put("/api/v1/meetings/{id}/minutes", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"baseVersionNumber":1,"content":{"overview":"","topics":[],"decisions":[],
                                 "openIssues":[]}}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
    }

    @Test
    void publishSendsVersionNumber() throws Exception {
        when(minutesService.publish(ACTOR, MEETING, 1)).thenReturn(VIEW);

        mvc.perform(post("/api/v1/meetings/{id}/minutes/publish", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"versionNumber\":1}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/meetings/{id}/minutes/publish", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        when(minutesService.publish(ACTOR, MEETING, 2))
                .thenThrow(new BusinessException(ErrorCode.MINUTES_EMPTY, "Minutes are empty"));
        mvc.perform(post("/api/v1/meetings/{id}/minutes/publish", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"versionNumber\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MINUTES_EMPTY"));
    }

    @Test
    void reopenReturnsView() throws Exception {
        when(minutesService.reopen(ACTOR, MEETING)).thenReturn(VIEW);

        mvc.perform(post("/api/v1/meetings/{id}/minutes/reopen", MEETING).with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void regenerateReturns202AndDefaultsReextractToFalse() throws Exception {
        ProcessingStateResponse pending = new ProcessingStateResponse(ProcessingStatus.PENDING, null, AT);
        when(minutesService.regenerate(ACTOR, MEETING, false)).thenReturn(pending);
        when(minutesService.regenerate(ACTOR, MEETING, true)).thenReturn(pending);

        mvc.perform(post("/api/v1/meetings/{id}/minutes/regenerate", MEETING).with(user()))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(post("/api/v1/meetings/{id}/minutes/regenerate", MEETING).with(user())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reextractTasks\":true}"))
                .andExpect(status().isAccepted());
        verify(minutesService).regenerate(ACTOR, MEETING, false);
        verify(minutesService).regenerate(ACTOR, MEETING, true);
    }

    @Test
    void regenerateErrorsKeepTheirStatus() throws Exception {
        when(minutesService.regenerate(ACTOR, MEETING, false))
                .thenThrow(new BusinessException(ErrorCode.REPROCESS_LIMIT_REACHED, "limit"))
                .thenThrow(new BusinessException(ErrorCode.TRANSCRIPT_EXPIRED, "expired"))
                .thenThrow(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE, "down"));

        mvc.perform(post("/api/v1/meetings/{id}/minutes/regenerate", MEETING).with(user()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPROCESS_LIMIT_REACHED"));
        mvc.perform(post("/api/v1/meetings/{id}/minutes/regenerate", MEETING).with(user()))
                .andExpect(status().isGone()).andExpect(jsonPath("$.code").value("TRANSCRIPT_EXPIRED"));
        mvc.perform(post("/api/v1/meetings/{id}/minutes/regenerate", MEETING).with(user()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_SERVICE_UNAVAILABLE"));
    }

    @Test
    void anonymousGets401() throws Exception {
        mvc.perform(get("/api/v1/meetings/{id}/minutes", MEETING)).andExpect(status().isUnauthorized());
        verifyNoInteractions(minutesService);
    }

    private static RequestPostProcessor user() {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
