package vn.meetmate.meeting.service.impl.export;

import org.springframework.stereotype.Component;

import java.io.IOException;

/** Chọn writer theo định dạng và dựng file. */
@Component
public class MinutesRenderer {

    public byte[] render(MinutesDocument doc, ExportFormat format) throws IOException {
        DocumentWriter writer = switch (format) {
            case MD -> new MarkdownWriter();
            case DOCX -> new DocxWriter();
            case PDF -> new PdfWriter();
        };
        return MinutesLayout.render(doc, writer);
    }
}
