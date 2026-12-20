package vn.meetmate.task.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse;
import vn.meetmate.task.dto.response.SuggestionListResponse;
import vn.meetmate.task.service.SuggestionService;

import java.util.UUID;

/** Việc AI gợi ý chờ duyệt (docs/api/task-service-openapi.yaml, tag Suggestions). */
@RestController
@RequestMapping("/api/v1/tasks/suggestions")
public class SuggestionController {

    private final SuggestionService suggestions;

    public SuggestionController(SuggestionService suggestions) {
        this.suggestions = suggestions;
    }

    /**
     * GET /api/v1/tasks/suggestions?meetingId=&teamId=&includeRejected=
     * Mục đích: Việc SUGGESTED (và REJECTED nếu yêu cầu) cho SCR-14, tab "Chờ duyệt", cảnh báo trước khi phát hành
     * biên bản (UC-TASK-02, UC-SUM-05). Quyền: chủ trì cuộc họp nguồn hoặc trưởng nhóm (BR-TASK-05).
     * Lỗi: 400 VALIDATION_ERROR (thiếu cả meetingId và teamId), 403 FORBIDDEN, 404 NOT_FOUND.
     */
    @GetMapping
    public SuggestionListResponse list(@AuthenticationPrincipal Actor actor,
                                       @RequestParam(required = false) UUID meetingId,
                                       @RequestParam(required = false) UUID teamId,
                                       @RequestParam(defaultValue = "false") boolean includeRejected) {
        return suggestions.list(actor, meetingId, teamId, includeRejected);
    }

    /**
     * POST /api/v1/tasks/suggestions/review
     * Mục đích: Chấp nhận, sửa rồi chấp nhận, hoặc loại nhiều việc gợi ý (UC-TASK-02). Mỗi việc xử lý riêng; lỗi
     * từng việc nằm trong results[].errorCode. Lỗi: 400 VALIDATION_ERROR, 403 FORBIDDEN,
     * 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @PostMapping("/review")
    public ReviewSuggestionsResponse review(@AuthenticationPrincipal Actor actor,
                                            @Valid @RequestBody ReviewSuggestionsRequest request) {
        return suggestions.review(actor, request);
    }
}
