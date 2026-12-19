package vn.meetmate.meeting.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.entity.Meeting;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeetingRepository extends JpaRepository<Meeting, UUID>, MeetingQueries {

    /**
     * Đọc cuộc họp với khóa chia sẻ (SELECT ... FOR SHARE) trong transaction đồng ý, vào phòng, rời phòng. Lần sửa
     * chính sách (termsVersion) hay kết thúc cuộc họp phải chờ transaction này xong, nên không có đồng ý ghi theo
     * termsVersion vừa bị thay, cũng không có người vào phòng sau khi cuộc họp đã kết thúc.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select m from Meeting m where m.id = :id")
    Optional<Meeting> findByIdForShare(@Param("id") UUID id);

    /** Gửi lặp cùng Idempotency-Key (UC-MEET-01 E5); key theo người tạo. */
    Optional<Meeting> findByHostIdAndIdempotencyKey(UUID hostId, String idempotencyKey);

    /**
     * UC-MEET-02 A1: chuyển SCHEDULED sang CANCELLED có điều kiện, tăng version. Trả 0 khi cuộc họp đã đổi trạng
     * thái; chỉ bên cập nhật được mới phát meeting.cancelled.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Meeting m set m.status = :cancelled, m.cancelledAt = :at, m.cancelledBy = :by,"
            + " m.cancelReason = :reason, m.updatedAt = :at, m.version = m.version + 1"
            + " where m.id = :id and m.status = :scheduled")
    int cancel(@Param("id") UUID id, @Param("by") UUID by, @Param("reason") String reason, @Param("at") Instant at,
               @Param("scheduled") MeetingStatus scheduled, @Param("cancelled") MeetingStatus cancelled);

    /**
     * NEN-MEET-01: hệ thống bỏ một người được mời khỏi cuộc họp còn ở trạng thái status, tăng version để
     * meeting.updated mang meetingVersion mới. Trả 0 khi trạng thái đã đổi.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Meeting m set m.updatedAt = :at, m.version = m.version + 1 where m.id = :id and m.status = :status")
    int touch(@Param("id") UUID id, @Param("at") Instant at, @Param("status") MeetingStatus status);

    /**
     * UC-MEET-06: SCHEDULED sang LIVE có điều kiện, lưu started_at và auto_end_at (V07), tăng version. Trả 0 khi
     * cuộc họp đã đổi trạng thái; chỉ bên cập nhật được mới phát meeting.started.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Meeting m set m.status = vn.meetmate.meeting.common.MeetingStatus.LIVE, m.startedAt = :at,"
            + " m.autoEndAt = :autoEndAt, m.updatedAt = :at, m.version = m.version + 1"
            + " where m.id = :id and m.status = vn.meetmate.meeting.common.MeetingStatus.SCHEDULED")
    int start(@Param("id") UUID id, @Param("at") Instant at, @Param("autoEndAt") Instant autoEndAt);

    /** UC-MEET-07: LIVE sang PAUSED hoặc ngược lại, có điều kiện, tăng version. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Meeting m set m.status = :to, m.updatedAt = :at, m.version = m.version + 1"
            + " where m.id = :id and m.status = :from")
    int changeStatus(@Param("id") UUID id, @Param("from") MeetingStatus from, @Param("to") MeetingStatus to,
                     @Param("at") Instant at);

    /**
     * UC-MEET-09: LIVE hoặc PAUSED sang ENDED có điều kiện, tăng version. Trả 0 khi đã kết thúc hoặc chưa bắt đầu.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Meeting m set m.status = vn.meetmate.meeting.common.MeetingStatus.ENDED, m.endedAt = :at,"
            + " m.endReason = :reason, m.updatedAt = :at, m.version = m.version + 1"
            + " where m.id = :id and m.status in (vn.meetmate.meeting.common.MeetingStatus.LIVE,"
            + " vn.meetmate.meeting.common.MeetingStatus.PAUSED)")
    int end(@Param("id") UUID id, @Param("at") Instant at, @Param("reason") EndReason reason);

    /** UC-MEET-09 A1: cuộc họp LIVE, PAUSED đã tới auto_end_at (idx_meetings_auto_end). */
    @Query(value = "SELECT id FROM meetings WHERE status IN ('LIVE','PAUSED') AND auto_end_at <= :now"
            + " ORDER BY auto_end_at LIMIT :limit", nativeQuery = true)
    List<String> findDueForAutoEnd(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** Bookmark cho payload meeting.ended. Bảng meeting_bookmarks chưa có entity, thêm ở UC-MEET-08. */
    @Query(value = "SELECT id AS bookmarkId, offset_ms AS offsetMs, note AS note, created_by AS createdBy"
            + " FROM meeting_bookmarks WHERE meeting_id = :meetingId ORDER BY offset_ms, created_at",
            nativeQuery = true)
    List<BookmarkRow> findBookmarks(@Param("meetingId") String meetingId);

    /** Một dòng meeting_bookmarks. */
    interface BookmarkRow {
        String getBookmarkId();

        Long getOffsetMs();

        String getNote();

        String getCreatedBy();
    }

    /** Người dùng đã đồng ý termsVersion hiện tại chưa (BR-MEET-05). */
    @Query(value = "SELECT COUNT(*) FROM meeting_consents c JOIN meetings m ON m.id = c.meeting_id"
            + " WHERE c.meeting_id = :meetingId AND c.user_id = :userId AND c.terms_version = m.terms_version",
            nativeQuery = true)
    long countCurrentConsents(@Param("meetingId") String meetingId, @Param("userId") String userId);

    /**
     * GET /internal/meetings/viewable: cuộc họp ENDED của nhóm mà người này được mời và chưa REMOVED (BR-TRANS-03).
     * Mới kết thúc đứng trước.
     */
    @Query(value = "SELECT m.id FROM meetings m JOIN meeting_participants p ON p.meeting_id = m.id"
            + " WHERE m.team_id = :teamId AND m.status = 'ENDED' AND p.user_id = :userId AND p.status <> 'REMOVED'"
            + " ORDER BY m.ended_at DESC", nativeQuery = true)
    List<String> findViewableIds(@Param("teamId") String teamId, @Param("userId") String userId);

    /** minutes.status của cuộc họp; rỗng khi chưa có biên bản (bảng minutes chưa có entity, thêm ở UC-SUM-01). */
    @Query(value = "SELECT status FROM minutes WHERE meeting_id = :meetingId", nativeQuery = true)
    Optional<String> findMinutesStatus(@Param("meetingId") String meetingId);
}
