package vn.meetmate.meeting.service.impl.export;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/** DOCX bằng Apache POI. Danh sách viết bằng ký tự đầu dòng để không cần bảng numbering của Word. */
final class DocxWriter implements DocumentWriter {
    private static final String FONT = "Arial";
    private final XWPFDocument doc = new XWPFDocument();

    @Override
    public void label(String text) {
        XWPFRun run = run(doc.createParagraph(), text, 11, true);
        run.setColor("C00000");
    }

    @Override
    public void title(String text) {
        run(doc.createParagraph(), text, 18, true);
    }

    @Override
    public void field(String name, String value) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setSpacingAfter(0);
        run(paragraph, name + ": ", 11, true);
        run(paragraph, value, 11, false);
    }

    @Override
    public void heading(String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setSpacingBefore(240);
        run(paragraph, text, 14, true);
    }

    @Override
    public void subheading(String text) {
        run(doc.createParagraph(), text, 12, true);
    }

    @Override
    public void paragraph(String text) {
        run(doc.createParagraph(), text, 11, false);
    }

    @Override
    public void bullets(List<String> items) {
        items.forEach(item -> listItem("\u2022 ", item));
    }

    @Override
    public void numbered(List<String> items) {
        for (int i = 0; i < items.size(); i++) {
            listItem((i + 1) + ". ", items.get(i));
        }
    }

    @Override
    public void table(List<String> header, List<List<String>> rows) {
        XWPFTable table = doc.createTable(rows.size() + 1, header.size());
        table.setWidth("100%");
        fill(table.getRow(0), header, true);
        for (int i = 0; i < rows.size(); i++) {
            fill(table.getRow(i + 1), rows.get(i), false);
        }
    }

    @Override
    public byte[] finish() throws IOException {
        try (doc; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            doc.write(bytes);
            return bytes.toByteArray();
        }
    }

    private void listItem(String marker, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setIndentationLeft(360);
        paragraph.setSpacingAfter(0);
        run(paragraph, marker + text, 11, false);
    }

    private static void fill(XWPFTableRow row, List<String> cells, boolean bold) {
        for (int i = 0; i < cells.size(); i++) {
            XWPFParagraph paragraph = row.getCell(i).getParagraphs().getFirst();
            run(paragraph, cells.get(i), 10, bold);
        }
    }

    private static XWPFRun run(XWPFParagraph paragraph, String text, int size, boolean bold) {
        XWPFRun run = paragraph.createRun();
        run.setFontFamily(FONT);
        run.setFontSize(size);
        run.setBold(bold);
        String[] lines = (text == null ? "" : text).split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                run.addBreak();
            }
            run.setText(lines[i], i);
        }
        return run;
    }
}
