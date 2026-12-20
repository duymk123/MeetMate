package vn.meetmate.meeting.service.impl.export;

import java.io.IOException;
import java.util.List;

/** Các khối trình bày dùng chung của ba định dạng xuất; MinutesLayout quyết định thứ tự. */
interface DocumentWriter {

    /** Dòng nhãn nổi bật ở đầu file: bản nháp, "Do AI tạo". */
    void label(String text);

    void title(String text);

    /** Một dòng "tên: giá trị" của phần thông tin cuộc họp. */
    void field(String name, String value);

    void heading(String text);

    void subheading(String text);

    void paragraph(String text);

    void bullets(List<String> items);

    void numbered(List<String> items);

    void table(List<String> header, List<List<String>> rows);

    byte[] finish() throws IOException;
}
