package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.entity.MeetingBookmark;

import java.time.Instant;
import java.util.UUID;

/** Bookmark trong meeting-service-openapi.yaml. createdBy lấy tên đã chụp ở meeting_participants. */
public record BookmarkResponse(UUID bookmarkId,
                               UUID meetingId,
                               PersonRef createdBy,
                               long offsetMs,
                               String note,
                               Instant createdAt) {

    public static BookmarkResponse from(MeetingBookmark bookmark, String creatorName) {
        return new BookmarkResponse(bookmark.getId(), bookmark.getMeetingId(),
                new PersonRef(bookmark.getCreatedBy(), creatorName, null), bookmark.getOffsetMs(), bookmark.getNote(),
                bookmark.getCreatedAt());
    }
}
