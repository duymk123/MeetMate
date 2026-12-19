package vn.meetmate.meeting.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.CreateBookmarkRequest;
import vn.meetmate.meeting.dto.response.BookmarkResponse;
import vn.meetmate.meeting.service.BookmarkService;

import java.util.List;
import java.util.UUID;

/** Bookmark (docs/api/meeting-service-openapi.yaml, tag Bookmarks; UC-MEET-08). */
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/bookmarks")
public class BookmarkController {
    private final BookmarkService bookmarks;

    public BookmarkController(BookmarkService bookmarks) {
        this.bookmarks = bookmarks;
    }

    /**
     * GET /api/v1/meetings/{meetingId}/bookmarks
     * Mục đích: Bookmark của cuộc họp, sắp theo offsetMs. Quyền: người được mời. Lỗi: 404 NOT_FOUND.
     */
    @GetMapping
    public List<BookmarkResponse> list(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return bookmarks.list(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/bookmarks
     * Mục đích: Đánh dấu thời điểm hiện tại, server tự tính offsetMs từ startedAt. Quyền: người tham gia đang JOINED,
     * cuộc họp LIVE. Lỗi: 400 VALIDATION_ERROR (note quá 200 ký tự), 404 NOT_FOUND, 409 INVALID_STATE,
     * BOOKMARK_LIMIT_REACHED.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BookmarkResponse create(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                   @Valid @RequestBody(required = false) CreateBookmarkRequest request) {
        return bookmarks.create(actor, meetingId, request == null ? null : request.note());
    }

    /**
     * DELETE /api/v1/meetings/{meetingId}/bookmarks/{bookmarkId}
     * Mục đích: Xóa bookmark của mình trước khi cuộc họp kết thúc. Lỗi: 404 NOT_FOUND (cả bookmark của người khác),
     * 409 INVALID_STATE.
     */
    @DeleteMapping("/{bookmarkId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                       @PathVariable UUID bookmarkId) {
        bookmarks.delete(actor, meetingId, bookmarkId);
    }
}
