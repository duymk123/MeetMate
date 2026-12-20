package vn.meetmate.meeting.controller;

import jakarta.validation.constraints.Min;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.service.MinutesExportService;
import vn.meetmate.meeting.service.impl.export.ExportFormat;

import java.util.UUID;

/** Xuất biên bản (docs/api/meeting-service-openapi.yaml, exportMinutes). */
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/minutes/export")
public class MinutesExportController {

    private final MinutesExportService exports;

    public MinutesExportController(MinutesExportService exports) {
        this.exports = exports;
    }

    /**
     * GET /api/v1/meetings/{meetingId}/minutes/export?format=md|docx|pdf&versionNumber=&includeTranscript=
     * Mục đích: file biên bản để desktop lưu (UC-SUM-06). Quyền: như GET biên bản (BR-SUM-04). Tên gợi ý trong
     * Content-Disposition. includeTranscript=true chưa hỗ trợ (A2 chờ ai-service).
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 500 EXPORT_FAILED.
     */
    @GetMapping
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                         @RequestParam String format,
                                         @RequestParam(required = false) @Min(1) Integer versionNumber,
                                         @RequestParam(defaultValue = "false") boolean includeTranscript) {
        var file = exports.export(actor, meetingId, ExportFormat.parse(format), versionNumber, includeTranscript);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.body());
    }
}
