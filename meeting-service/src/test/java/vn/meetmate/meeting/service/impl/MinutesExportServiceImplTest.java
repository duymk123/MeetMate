package vn.meetmate.meeting.service.impl;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.client.TaskClient;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.BusinessRole;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.Minutes;
import vn.meetmate.meeting.entity.MinutesVersion;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.repository.MinutesVersionRepository;
import vn.meetmate.meeting.service.MinutesExportService.ExportedFile;
import vn.meetmate.meeting.service.impl.export.ExportFormat;
import vn.meetmate.meeting.service.impl.export.MinutesRenderer;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** DUY-32: UC-SUM-06 chọn phiên bản theo quyền, nhãn bản nháp và "Do AI tạo", nội dung ba định dạng. */
class MinutesExportServiceImplTest {
    private static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final UUID MINUTES = UUID.fromString("dddddddd-dddd-4ddd-8ddd-dddddddddddd");
    private static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID OUTSIDER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Instant STARTED = Instant.parse("2026-12-13T02:00:00Z");
    private static final Actor HOST = new Actor(LAN, BusinessRole.USER, "lan@meetmate.local");
    private static final Actor NOT_INVITED = new Actor(OUTSIDER, BusinessRole.USER, "x@meetmate.local");

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MinutesRepository minutesRepository = mock(MinutesRepository.class);
    private final MinutesVersionRepository versions = mock(MinutesVersionRepository.class);
    private final TeamClient teamClient = mock(TeamClient.class);
    private final TaskClient taskClient = mock(TaskClient.class);
    private MinutesExportServiceImpl service;
    private Minutes minutes;

    @BeforeEach
    void setUp() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new MinutesExportServiceImpl(meetings, minutesRepository, versions, teamClient, taskClient,
                new MinutesRenderer(), transactions);
        when(meetings.findById(MEETING)).thenReturn(Optional.of(meeting()));
        minutes = new Minutes(MINUTES, MEETING, null);
        minutes.setLatestVersionNumber(2);
        when(minutesRepository.findByMeetingId(MEETING)).thenReturn(Optional.of(minutes));
        when(versions.findByMinutesIdAndVersionNumber(MINUTES, 1)).thenReturn(Optional.of(
                MinutesVersion.fromAi(MINUTES, 1, content("Bản AI"), 1, UUID.randomUUID(), "v1", STARTED)));
        when(versions.findByMinutesIdAndVersionNumber(MINUTES, 2)).thenReturn(Optional.of(
                MinutesVersion.fromHost(MINUTES, 2, content("Chốt phạm vi sprint 4 | demo"), LAN, STARTED)));
        when(taskClient.meetingTasks(MEETING)).thenReturn(List.of(new TaskClient.TaskSummary(UUID.randomUUID(),
                "Hoàn thiện màn hình biên bản", "IN_PROGRESS", new TaskClient.Assignee(MINH, "Minh"),
                Instant.parse("2026-12-17T10:00:00Z"))));
    }

    @Test
    void hostExportsLatestDraftAsMarkdownWithDraftLabelAndTaskTable() {
        ExportedFile file = service.export(HOST, MEETING, ExportFormat.MD, null, false);

        assertThat(file.fileName()).isEqualTo("2026-12-13-hop-sprint-3-ke-hoach-demo.md");
        assertThat(file.contentType()).startsWith("text/markdown");
        String md = new String(file.body(), StandardCharsets.UTF_8);
        assertThat(md).startsWith("> **Bản nháp, chưa phát hành**")
                .doesNotContain("Do AI tạo")
                .contains("# Họp sprint 3: kế hoạch & demo")
                .contains("- Nhóm: Nhóm đồ án MeetMate")
                .contains("- Thời gian: 13/12/2026 09:00 đến 10:00 (Asia/Ho_Chi_Minh)")
                .contains("- Chủ trì: Lan")
                .contains("- Người tham gia: Lan, Hà, Minh")
                .contains("1. Demo phiên âm")
                .contains("Chốt phạm vi sprint 4 | demo")
                .contains("### Phiên âm trực tiếp")
                .contains("- Độ trễ dưới 3 giây")
                .contains("- Dùng faster-whisper")
                .contains("- Thiếu dữ liệu giọng thật (Liên quan: Hà)")
                .contains("| Hoàn thiện màn hình biên bản | Minh | 17/12/2026 17:00 | Đang làm |");
    }

    @Test
    void aiVersionIsLabelledAndPublishedVersionHasNoDraftLabel() {
        minutes.setStatus(MinutesStatus.PUBLISHED);
        minutes.setPublishedVersionNumber(1);

        String md = new String(service.export(HOST, MEETING, ExportFormat.MD, 1, false).body(),
                StandardCharsets.UTF_8);

        assertThat(md).startsWith("> **Do AI tạo**").doesNotContain("Bản nháp");
    }

    @Test
    void notInvitedMemberGetsOnlyThePublishedVersion() {
        assertThatThrownBy(() -> service.export(NOT_INVITED, MEETING, ExportFormat.MD, null, false))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        minutes.setStatus(MinutesStatus.PUBLISHED);
        minutes.setPublishedVersionNumber(1);
        assertThatThrownBy(() -> service.export(NOT_INVITED, MEETING, ExportFormat.MD, 2, false))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        String md = new String(service.export(NOT_INVITED, MEETING, ExportFormat.MD, null, false).body(),
                StandardCharsets.UTF_8);
        assertThat(md).contains("Bản AI").doesNotContain("Bản nháp");
        verify(teamClient, org.mockito.Mockito.atLeastOnce()).getMember(TEAM, OUTSIDER);
    }

    @Test
    void missingOrPurgedMinutesAndTranscriptAppendixAreRejected() {
        assertThatThrownBy(() -> service.export(HOST, MEETING, ExportFormat.MD, 9, false))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        minutes.setPurgedAt(STARTED);
        assertThatThrownBy(() -> service.export(HOST, MEETING, ExportFormat.MD, null, false))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThatThrownBy(() -> service.export(HOST, MEETING, ExportFormat.PDF, null, true))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
    }

    @Test
    void taskServiceErrorIsExportFailed() {
        when(taskClient.meetingTasks(MEETING)).thenThrow(new BusinessException(ErrorCode.EXPORT_FAILED, "x"));

        assertThatThrownBy(() -> service.export(HOST, MEETING, ExportFormat.DOCX, null, false))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EXPORT_FAILED));
    }

    @Test
    void docxKeepsVietnameseText() throws Exception {
        ExportedFile file = service.export(HOST, MEETING, ExportFormat.DOCX, null, false);

        assertThat(file.fileName()).endsWith(".docx");
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(file.body()));
             XWPFWordExtractor text = new XWPFWordExtractor(doc)) {
            assertThat(text.getText()).contains("Bản nháp, chưa phát hành", "Họp sprint 3: kế hoạch & demo",
                    "Người tham gia: Lan, Hà, Minh", "Hoàn thiện màn hình biên bản", "Đang làm");
            assertThat(doc.getTables()).singleElement()
                    .satisfies(table -> assertThat(table.getNumberOfRows()).isEqualTo(2));
        }
    }

    @Test
    void pdfEmbedsFontAndKeepsVietnameseText() throws Exception {
        ExportedFile file = service.export(HOST, MEETING, ExportFormat.PDF, null, false);

        assertThat(file.contentType()).isEqualTo("application/pdf");
        assertThat(new String(file.body(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        PdfReader reader = new PdfReader(file.body());
        try {
            String page = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(page).contains("Họp sprint 3", "Người tham gia", "Hoàn thiện màn hình biên bản");
        } finally {
            reader.close();
        }
    }

    @Test
    void fileNameDropsVietnameseMarksAndFallsBack() {
        assertThat(MinutesExportServiceImpl.fileName(new vn.meetmate.meeting.service.impl.export.MinutesDocument(
                "Đánh giá ĐỒ ÁN", "Nhóm", java.time.ZoneId.of("Asia/Ho_Chi_Minh"), STARTED, null, "Lan", List.of(),
                List.of(), false, false, MinutesContent.empty(), List.of(), List.of()), ExportFormat.PDF))
                .isEqualTo("2026-12-13-danh-gia-do-an.pdf");
        assertThat(MinutesExportServiceImpl.fileName(new vn.meetmate.meeting.service.impl.export.MinutesDocument(
                "!!!", "Nhóm", java.time.ZoneId.of("UTC"), null, null, "Lan", List.of(), List.of(), false, false,
                MinutesContent.empty(), List.of(), List.of()), ExportFormat.MD)).isEqualTo("bien-ban.md");
        verifyNoInteractions(taskClient);
    }

    private static MinutesContent content(String overview) {
        return new MinutesContent(overview,
                List.of(new MinutesContent.Topic("Phiên âm trực tiếp",
                        List.of(new MinutesContent.Item("Độ trễ dưới 3 giây", List.of())), List.of())),
                List.of(new MinutesContent.Item("Dùng faster-whisper", List.of())),
                List.of(new MinutesContent.OpenIssue("Thiếu dữ liệu giọng thật", List.of(HA))));
    }

    private static Meeting meeting() {
        Meeting meeting = new Meeting();
        meeting.setId(MEETING);
        meeting.setTeamId(TEAM);
        meeting.setTeamName("Nhóm đồ án MeetMate");
        meeting.setTimezone("Asia/Ho_Chi_Minh");
        meeting.setTitle("Họp sprint 3: kế hoạch & demo");
        meeting.setHostId(LAN);
        meeting.setStatus(MeetingStatus.ENDED);
        meeting.setCaptureMode(CaptureMode.PER_DEVICE);
        meeting.setLlmMode(LlmMode.EXTERNAL_API);
        meeting.setTranscriptRetentionDays(90);
        meeting.setFocusLevel(FocusLevel.MEDIUM);
        meeting.setStartedAt(STARTED);
        meeting.setEndedAt(STARTED.plusSeconds(3600));
        meeting.setEndReason(EndReason.HOST_ENDED);
        meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), 1, "Demo phiên âm"));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), MINH, "Minh", ParticipantRole.PARTICIPANT,
                true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), LAN, "Lan", ParticipantRole.HOST, true));
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), HA, "Hà", ParticipantRole.PARTICIPANT, true));
        MeetingParticipant removed = new MeetingParticipant(UUID.randomUUID(), UUID.randomUUID(), "Tú",
                ParticipantRole.PARTICIPANT, true);
        removed.setStatus(ParticipantStatus.REMOVED);
        meeting.addParticipant(removed);
        return meeting;
    }
}
