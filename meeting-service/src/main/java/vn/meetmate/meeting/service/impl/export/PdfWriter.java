package vn.meetmate.meeting.service.impl.export;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/** PDF A4 bằng OpenPDF, nhúng Liberation Sans (openpdf-fonts-extra) để hiện đủ dấu tiếng Việt. */
final class PdfWriter implements DocumentWriter {
    private static final BaseFont REGULAR = font("liberation/LiberationSans-Regular.ttf");
    private static final BaseFont BOLD = font("liberation/LiberationSans-Bold.ttf");

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final Document doc = new Document(PageSize.A4, 50, 50, 50, 50);

    PdfWriter() {
        com.lowagie.text.pdf.PdfWriter.getInstance(doc, bytes);
        doc.open();
    }

    @Override
    public void label(String text) {
        add(new Paragraph(text, new Font(BOLD, 11, Font.NORMAL, new Color(0xC0, 0, 0))));
    }

    @Override
    public void title(String text) {
        Paragraph title = new Paragraph(text, new Font(BOLD, 18));
        title.setSpacingAfter(8);
        add(title);
    }

    @Override
    public void field(String name, String value) {
        Paragraph paragraph = new Paragraph();
        paragraph.add(new Chunk(name + ": ", new Font(BOLD, 11)));
        paragraph.add(new Chunk(value == null ? "" : value, new Font(REGULAR, 11)));
        add(paragraph);
    }

    @Override
    public void heading(String text) {
        Paragraph heading = new Paragraph(text, new Font(BOLD, 14));
        heading.setSpacingBefore(12);
        heading.setSpacingAfter(4);
        add(heading);
    }

    @Override
    public void subheading(String text) {
        Paragraph heading = new Paragraph(text, new Font(BOLD, 12));
        heading.setSpacingBefore(4);
        add(heading);
    }

    @Override
    public void paragraph(String text) {
        add(new Paragraph(text, new Font(REGULAR, 11)));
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
        PdfPTable table = new PdfPTable(new float[]{4, 2.5f, 2.5f, 2});
        table.setWidthPercentage(100);
        table.setSpacingBefore(4);
        table.setHeaderRows(1);
        header.forEach(cell -> table.addCell(cell(cell, new Font(BOLD, 10), new Color(0xEE, 0xEE, 0xEE))));
        rows.forEach(row -> row.forEach(cell -> table.addCell(cell(cell, new Font(REGULAR, 10), null))));
        add(table);
    }

    @Override
    public byte[] finish() {
        doc.close();
        return bytes.toByteArray();
    }

    private void listItem(String marker, String text) {
        Paragraph item = new Paragraph(marker + text, new Font(REGULAR, 11));
        item.setIndentationLeft(16);
        add(item);
    }

    private static PdfPCell cell(String text, Font font, Color background) {
        PdfPCell cell = new PdfPCell(new Phrase(text == null ? "" : text, font));
        cell.setPadding(4);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        if (background != null) {
            cell.setBackgroundColor(background);
        }
        return cell;
    }

    private void add(Element element) {
        try {
            doc.add(element);
        } catch (DocumentException error) {
            throw new IllegalStateException("Cannot write PDF element", error);
        }
    }

    private static BaseFont font(String resource) {
        try (InputStream in = PdfWriter.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing font " + resource);
            }
            return BaseFont.createFont(resource, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, in.readAllBytes(),
                    null);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
