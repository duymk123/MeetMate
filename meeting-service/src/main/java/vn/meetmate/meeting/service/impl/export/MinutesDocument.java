package vn.meetmate.meeting.service.impl.export;

import vn.meetmate.meeting.dto.MinutesContent;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Nội dung một file xuất (UC-SUM-06 bước 2), đã chọn phiên bản theo quyền. Các renderer chỉ trình bày, không quyết định
 * quyền. Không log đối tượng này (P13).
 */
public record MinutesDocument(String title,
                              String teamName,
                              ZoneId zone,
                              Instant startedAt,
                              Instant endedAt,
                              String hostName,
                              List<String> participants,
                              List<String> agenda,
                              boolean draft,
                              boolean aiGenerated,
                              MinutesContent content,
                              List<OpenIssue> openIssues,
                              List<TaskRow> tasks) {

    public static final String DRAFT_LABEL = "Bản nháp, chưa phát hành";
    public static final String AI_LABEL = "Do AI tạo";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Vấn đề còn mở kèm tên người được nhắc. */
    public record OpenIssue(String text, List<String> mentioned) {
    }

    /** Một dòng bảng công việc, trạng thái lúc xuất. */
    public record TaskRow(String title, String assignee, Instant dueAt, String status) {
    }

    /** "13/12/2026 09:00 đến 10:00 (Asia/Ho_Chi_Minh)". */
    public String timeRange() {
        if (startedAt == null) {
            return "";
        }
        String start = DATE_TIME.format(startedAt.atZone(zone));
        String end = endedAt == null ? "" : " đến " + (sameDay() ? TIME : DATE_TIME).format(endedAt.atZone(zone));
        return start + end + " (" + zone.getId() + ")";
    }

    public String due(TaskRow task) {
        return task.dueAt() == null ? "" : DATE_TIME.format(task.dueAt().atZone(zone));
    }

    public String date() {
        return startedAt == null ? "" : DATE.format(startedAt.atZone(zone));
    }

    /** Nhãn đầu file: bản nháp (A1) và "Do AI tạo" (BR-SUM-04). */
    public List<String> labels() {
        if (draft && aiGenerated) {
            return List.of(DRAFT_LABEL, AI_LABEL);
        }
        if (draft) {
            return List.of(DRAFT_LABEL);
        }
        return aiGenerated ? List.of(AI_LABEL) : List.of();
    }

    public static String statusLabel(String status) {
        return switch (status == null ? "" : status) {
            case "OPEN" -> "Chưa làm";
            case "IN_PROGRESS" -> "Đang làm";
            case "DONE" -> "Hoàn thành";
            default -> status == null ? "" : status;
        };
    }

    private boolean sameDay() {
        return startedAt.atZone(zone).toLocalDate().equals(endedAt.atZone(zone).toLocalDate());
    }
}
