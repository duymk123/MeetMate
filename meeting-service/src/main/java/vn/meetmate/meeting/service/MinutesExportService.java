package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.service.impl.export.ExportFormat;

import java.util.UUID;

/** UC-SUM-06: xuất biên bản ra Markdown, DOCX, PDF. */
public interface MinutesExportService {

    /** File đã dựng; fileName là tên gợi ý `<ngày>-<tiêu đề>.<đuôi>`, chỉ ký tự ASCII. */
    record ExportedFile(String fileName, String contentType, byte[] body) {
    }

    /**
     * @param versionNumber null là phiên bản người gọi đang xem theo quyền (BR-SUM-04)
     */
    ExportedFile export(Actor actor, UUID meetingId, ExportFormat format, Integer versionNumber,
                        boolean includeTranscript);
}
