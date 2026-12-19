package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.meeting.entity.MeetingPause;

import java.util.Optional;
import java.util.UUID;

public interface MeetingPauseRepository extends JpaRepository<MeetingPause, UUID> {

    /** Khoảng tạm dừng đang mở của cuộc họp (uk_meeting_pauses_open: tối đa một). */
    Optional<MeetingPause> findByMeetingIdAndResumedAtMsIsNull(UUID meetingId);
}
