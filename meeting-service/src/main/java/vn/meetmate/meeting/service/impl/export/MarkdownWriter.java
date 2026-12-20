package vn.meetmate.meeting.service.impl.export;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** Markdown UTF-8. Văn bản người dùng nằm trên một dòng, ký tự | trong bảng được thoát. */
final class MarkdownWriter implements DocumentWriter {
    private final StringBuilder out = new StringBuilder();

    @Override
    public void label(String text) {
        out.append("> **").append(oneLine(text)).append("**\n\n");
    }

    @Override
    public void title(String text) {
        out.append("# ").append(oneLine(text)).append("\n\n");
    }

    @Override
    public void field(String name, String value) {
        out.append("- ").append(name).append(": ").append(oneLine(value)).append('\n');
    }

    @Override
    public void heading(String text) {
        out.append("\n## ").append(oneLine(text)).append("\n\n");
    }

    @Override
    public void subheading(String text) {
        out.append("### ").append(oneLine(text)).append("\n\n");
    }

    @Override
    public void paragraph(String text) {
        out.append(text.strip()).append("\n\n");
    }

    @Override
    public void bullets(List<String> items) {
        items.forEach(item -> out.append("- ").append(oneLine(item)).append('\n'));
        out.append('\n');
    }

    @Override
    public void numbered(List<String> items) {
        for (int i = 0; i < items.size(); i++) {
            out.append(i + 1).append(". ").append(oneLine(items.get(i))).append('\n');
        }
        out.append('\n');
    }

    @Override
    public void table(List<String> header, List<List<String>> rows) {
        row(header);
        out.append('|').append(" --- |".repeat(header.size())).append('\n');
        rows.forEach(this::row);
        out.append('\n');
    }

    @Override
    public byte[] finish() {
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private void row(List<String> cells) {
        out.append('|');
        cells.forEach(cell -> out.append(' ').append(oneLine(cell).replace("|", "\\|")).append(" |"));
        out.append('\n');
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replaceAll("\\s*\\R\\s*", " ").strip();
    }
}
