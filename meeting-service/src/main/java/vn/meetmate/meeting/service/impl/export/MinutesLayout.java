package vn.meetmate.meeting.service.impl.export;

import vn.meetmate.meeting.dto.MinutesContent;

import java.io.IOException;
import java.util.List;

/** Thứ tự các phần của file xuất theo UC-SUM-06 bước 2, giống nhau cho Markdown, DOCX, PDF. */
final class MinutesLayout {
    static final String NONE = "Không có";

    private MinutesLayout() {
    }

    static byte[] render(MinutesDocument doc, DocumentWriter out) throws IOException {
        doc.labels().forEach(out::label);
        out.title(doc.title());
        out.field("Nhóm", doc.teamName());
        out.field("Thời gian", doc.timeRange());
        out.field("Chủ trì", doc.hostName());
        out.field("Người tham gia", doc.participants().isEmpty() ? NONE : String.join(", ", doc.participants()));

        if (!doc.agenda().isEmpty()) {
            out.heading("Chương trình họp");
            out.numbered(doc.agenda());
        }

        MinutesContent content = doc.content();
        out.heading("Tóm tắt chung");
        out.paragraph(content.overview().isBlank() ? NONE : content.overview());

        out.heading("Chủ đề");
        if (content.topics().isEmpty()) {
            out.paragraph(NONE);
        }
        for (MinutesContent.Topic topic : content.topics()) {
            out.subheading(topic.title());
            if (!topic.points().isEmpty()) {
                out.bullets(topic.points().stream().map(MinutesContent.Item::text).toList());
            }
        }

        out.heading("Quyết định");
        listOrNone(out, content.decisions().stream().map(MinutesContent.Item::text).toList());

        out.heading("Vấn đề còn mở");
        listOrNone(out, doc.openIssues().stream().map(issue -> issue.mentioned().isEmpty() ? issue.text()
                : issue.text() + " (Liên quan: " + String.join(", ", issue.mentioned()) + ")").toList());

        out.heading("Công việc");
        if (doc.tasks().isEmpty()) {
            out.paragraph(NONE);
        } else {
            out.table(List.of("Việc", "Người phụ trách", "Hạn", "Trạng thái"), doc.tasks().stream()
                    .map(task -> List.of(task.title(), task.assignee() == null ? "" : task.assignee(), doc.due(task),
                            MinutesDocument.statusLabel(task.status())))
                    .toList());
        }
        return out.finish();
    }

    private static void listOrNone(DocumentWriter out, List<String> items) {
        if (items.isEmpty()) {
            out.paragraph(NONE);
        } else {
            out.bullets(items);
        }
    }
}
