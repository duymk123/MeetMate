package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.response.BookmarkResponse;

import java.util.List;
import java.util.UUID;

/** UC-MEET-08. Người không được mời hoặc đã REMOVED nhận 404 như cuộc họp không tồn tại. */
public interface BookmarkService {

    /** Cuộc họp LIVE, người gọi JOINED; offsetMs server tự tính từ startedAt. note rỗng lưu null. */
    BookmarkResponse create(Actor actor, UUID meetingId, String note);

    /** Bookmark của cuộc họp, sắp theo offsetMs. */
    List<BookmarkResponse> list(Actor actor, UUID meetingId);

    /** Chỉ người tạo, trước khi cuộc họp kết thúc; bookmark của người khác trả 404. */
    void delete(Actor actor, UUID meetingId, UUID bookmarkId);
}
