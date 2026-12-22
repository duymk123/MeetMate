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
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.StatsPeriod;
import vn.meetmate.meeting.config.SecurityConfig;
import vn.meetmate.meeting.config.SecurityProperties;
import vn.meetmate.meeting.dto.request.ImportMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingStatsResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.service.MeetingImportService;
import vn.meetmate.meeting.service.MeetingService.CreateResult;
import vn.meetmate.meeting.service.MeetingStatsService;
import vn.meetmate.meeting.service.MinutesExportService;
import vn.meetmate.meeting.service.MinutesExportService.ExportedFile;
import vn.meetmate.meeting.service.impl.export.ExportFormat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** DUY-31, DUY-32, DUY-33: mã HTTP, hình JSON và header của nhập, xuất, thống kê. */
@WebMvcTest({MeetingImportController.class, MinutesExportController.class, AdminMeetingController.class})
@Import({SecurityConfig.class, ImportExportStatsControllerTest.Config.class})
class ImportExportStatsControllerTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID RECORDING = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final Actor ACTOR = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final Actor ADMIN = new Actor(LAN, BusinessRole.ADMIN, "admin@meetmate.local");
    private static final String BODY = """
            {"teamId":"%s","title":"Họp sprint 2","occurredAt":"2026-12-12T02:00:00Z",
             "recordingId":"%s","consentConfirmed":true}""".formatted(TEAM, RECORDING);

    @TestConfiguration
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Config {
    }

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private MeetingImportService importService;
    @MockitoBean
    private MinutesExportService exports;
    @MockitoBean
    private MeetingStatsService stats;

    @Test
    void importReturns201AndReplay200() throws Exception {
        when(importService.importMeeting(eq(ACTOR), any(ImportMeetingRequest.class), eq("key-1")))
                .thenReturn(new CreateResult(detail(), true));
        when(importService.importMeeting(eq(ACTOR), any(ImportMeetingRequest.class), eq("key-2")))
                .thenReturn(new CreateResult(detail(), false));

        mvc.perform(post("/api/v1/meetings/imports").with(user(ACTOR)).header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ENDED"))
                .andExpect(jsonPath("$.captureMode").value("IMPORT"))
                .andExpect(jsonPath("$.focusPolicy.enabled").value(false));
        mvc.perform(post("/api/v1/meetings/imports").with(user(ACTOR)).header("Idempotency-Key", "key-2")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void importValidatesBodyAndKeepsConsentRequiredAt400() throws Exception {
        mvc.perform(post("/api/v1/meetings/imports").with(user(ACTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"teamId\":\"" + TEAM + "\",\"title\":\"ab\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(importService);

        when(importService.importMeeting(eq(ACTOR), any(ImportMeetingRequest.class), any())).thenThrow(
                BusinessException.withStatus(ErrorCode.CONSENT_REQUIRED, 400, "consentConfirmed: must be true"));
        mvc.perform(post("/api/v1/meetings/imports").with(user(ACTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
    }

    @Test
    void importRecordingNotReadyIs409() throws Exception {
        when(importService.importMeeting(eq(ACTOR), any(ImportMeetingRequest.class), any())).thenThrow(
                new BusinessException(ErrorCode.RECORDING_NOT_READY, "Recording is not ready for this user"));

        mvc.perform(post("/api/v1/meetings/imports").with(user(ACTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECORDING_NOT_READY"));
    }

    @Test
    void exportReturnsFileWithSuggestedName() throws Exception {
        byte[] body = "# Họp sprint 3\n".getBytes(StandardCharsets.UTF_8);
        when(exports.export(ACTOR, MEETING, ExportFormat.MD, 2, false)).thenReturn(
                new ExportedFile("2026-12-13-hop-sprint-3.md", ExportFormat.MD.contentType(), body));

        mvc.perform(get("/api/v1/meetings/{id}/minutes/export", MEETING).param("format", "md")
                        .param("versionNumber", "2").with(user(ACTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/markdown;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"2026-12-13-hop-sprint-3.md\""))
                .andExpect(content().bytes(body));
    }

    @Test
    void exportRejectsUnknownFormatAndMapsExportFailed() throws Exception {
        mvc.perform(get("/api/v1/meetings/{id}/minutes/export", MEETING).param("format", "odt").with(user(ACTOR)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/api/v1/meetings/{id}/minutes/export", MEETING).with(user(ACTOR)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(exports);

        when(exports.export(ACTOR, MEETING, ExportFormat.PDF, null, false)).thenThrow(
                new BusinessException(ErrorCode.EXPORT_FAILED, "Cannot build export file"));
        mvc.perform(get("/api/v1/meetings/{id}/minutes/export", MEETING).param("format", "pdf").with(user(ACTOR)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("EXPORT_FAILED"));
    }

    @Test
    void adminReadsMeetingStats() throws Exception {
        Map<String, Long> byMode = new LinkedHashMap<>();
        byMode.put("PER_DEVICE", 3L);
        byMode.put("IMPORT", 1L);
        when(stats.stats(StatsPeriod.DAYS_7)).thenReturn(new MeetingStatsResponse(StatsPeriod.DAYS_7, 4, 230, 1, 2,
                byMode, Map.of("SCHEDULED", 2L, "LIVE", 1L, "PAUSED", 0L, "ENDED", 3L, "CANCELLED", 1L)));

        mvc.perform(get("/api/v1/admin/meetings/stats").param("period", "7d").with(user(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("7d"))
                .andExpect(jsonPath("$.meetingsHeld").value(4))
                .andExpect(jsonPath("$.totalMinutes").value(230))
                .andExpect(jsonPath("$.importedMeetings").value(1))
                .andExpect(jsonPath("$.minutesPublished").value(2))
                .andExpect(jsonPath("$.byCaptureMode.PER_DEVICE").value(3))
                .andExpect(jsonPath("$.byStatus.SCHEDULED").value(2))
                .andExpect(jsonPath("$.byStatus.ENDED").value(3))
                .andExpect(jsonPath("$.byStatus.PAUSED").value(0));
    }

    @Test
    void statsNeedAdminAndKnownPeriod() throws Exception {
        mvc.perform(get("/api/v1/admin/meetings/stats").with(user(ACTOR)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/meetings/stats").param("period", "365d").with(user(ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(stats);
    }

    private static RequestPostProcessor user(Actor actor) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(actor, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + actor.role().name()))));
    }

    private static MeetingDetailResponse detail() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 2");
        meeting.setHostId(LAN);
        meeting.setStatus(MeetingStatus.ENDED);
        meeting.setCaptureMode(CaptureMode.IMPORT);
        meeting.setStartedAt(Instant.parse("2026-12-12T02:00:00Z"));
        meeting.setEndedAt(Instant.parse("2026-12-12T03:00:00Z"));
        meeting.setEndReason(EndReason.IMPORTED);
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setVersion(0L);
        MeetingParticipant host = new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true);
        meeting.addParticipant(host);
        return MeetingDetailResponse.from(meeting, host, false);
    }
}
