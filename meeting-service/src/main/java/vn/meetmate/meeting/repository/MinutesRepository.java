package vn.meetmate.meeting.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.meeting.entity.Minutes;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface MinutesRepository extends JpaRepository<Minutes, UUID> {

    /** uk_minutes_meeting: mỗi cuộc họp tối đa một biên bản. */
    Optional<Minutes> findByMeetingId(UUID meetingId);

    /**
     * Khóa biên bản (FOR UPDATE) trước khi thêm phiên bản hoặc đổi trạng thái, để số phiên bản tăng đúng một
     * (BR-SUM-03) và lần lưu của chủ trì không chen giữa lúc AI thêm phiên bản.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Minutes m where m.meetingId = :meetingId")
    Optional<Minutes> findByMeetingIdForUpdate(@Param("meetingId") UUID meetingId);

    /** UC-ADM-05: số biên bản phát hành từ from (published_at là lần phát hành gần nhất). */
    long countByPublishedAtGreaterThanEqual(Instant from);
}
