package vn.meetmate.focus.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.dto.response.MyFocusMeeting;
import vn.meetmate.focus.entity.FocusSession;

import java.util.Optional;
import java.util.UUID;

public interface FocusSessionRepository extends JpaRepository<FocusSession, UUID> {

    Optional<FocusSession> findByMeetingIdAndUserId(UUID meetingId, UUID userId);

    boolean existsByMeetingIdAndUserId(UUID meetingId, UUID userId);

    /**
     * UC-FOCUS-06 bước 1: cuộc họp người dùng từng được giám sát còn dữ liệu, cuộc họp mới nhất trước. Job xóa dữ
     * liệu xóa luôn focus_sessions, nên cuộc họp đã xóa tự mất khỏi danh sách.
     */
    @Query(value = """
            select new vn.meetmate.focus.dto.response.MyFocusMeeting(
              p.meetingId, p.meetingTitle, p.meetingEndedAt,
              (select count(w) from FocusWarning w where w.sessionId = s.id
                 and w.status <> vn.meetmate.focus.common.WarningStatus.DISMISSED),
              r.disputeDeadline)
            from FocusSession s
              join MeetingFocusPolicy p on p.meetingId = s.meetingId
              left join FocusReport r on r.meetingId = s.meetingId
            where s.userId = :userId
            order by p.meetingStartedAt desc, p.meetingId
            """, countQuery = "select count(s) from FocusSession s where s.userId = :userId")
    Page<MyFocusMeeting> findMyMeetings(@Param("userId") UUID userId, Pageable pageable);
}
