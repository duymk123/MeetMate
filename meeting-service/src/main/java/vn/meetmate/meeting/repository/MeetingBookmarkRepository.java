package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.meeting.entity.MeetingBookmark;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeetingBookmarkRepository extends JpaRepository<MeetingBookmark, UUID> {

    /** Giới hạn 100 bookmark một cuộc họp (UC-MEET-08). */
    long countByMeetingId(UUID meetingId);

    /** idx_meeting_bookmarks_meeting (meeting_id, offset_ms). */
    List<MeetingBookmark> findByMeetingIdOrderByOffsetMsAscCreatedAtAsc(UUID meetingId);

    Optional<MeetingBookmark> findByIdAndMeetingId(UUID id, UUID meetingId);
}
