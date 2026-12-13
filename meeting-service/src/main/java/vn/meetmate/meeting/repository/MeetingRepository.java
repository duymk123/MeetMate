package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.meeting.entity.Meeting;

import java.util.Optional;
import java.util.UUID;

public interface MeetingRepository extends JpaRepository<Meeting, UUID> {

    /** Gửi lặp cùng Idempotency-Key (UC-MEET-01 E5); key theo người tạo. */
    Optional<Meeting> findByHostIdAndIdempotencyKey(UUID hostId, String idempotencyKey);

    /** Người dùng đã đồng ý termsVersion hiện tại chưa (BR-MEET-05). */
    @Query(value = "SELECT COUNT(*) FROM meeting_consents c JOIN meetings m ON m.id = c.meeting_id"
            + " WHERE c.meeting_id = :meetingId AND c.user_id = :userId AND c.terms_version = m.terms_version",
            nativeQuery = true)
    long countCurrentConsents(@Param("meetingId") String meetingId, @Param("userId") String userId);
}
