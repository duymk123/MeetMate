package vn.meetmate.meeting.service.impl.export;

import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.exception.BusinessException;

/** Định dạng xuất biên bản (UC-SUM-06), giá trị query format của OpenAPI. */
public enum ExportFormat {
    MD("md", "text/markdown;charset=UTF-8"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    PDF("pdf", "application/pdf");

    private final String extension;
    private final String contentType;

    ExportFormat(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    public static ExportFormat parse(String value) {
        for (ExportFormat format : values()) {
            if (format.extension.equals(value)) {
                return format;
            }
        }
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "format: must be md, docx or pdf");
    }
}
