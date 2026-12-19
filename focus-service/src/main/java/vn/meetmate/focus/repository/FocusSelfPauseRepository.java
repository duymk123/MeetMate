package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.FocusSelfPause;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FocusSelfPauseRepository extends JpaRepository<FocusSelfPause, UUID> {
    List<FocusSelfPause> findBySessionId(UUID sessionId);

    /** Khoảng tự tạm dừng đang mở; mỗi phiên tối đa một (uk_focus_self_pauses_open). */
    Optional<FocusSelfPause> findBySessionIdAndResumedAtIsNull(UUID sessionId);

    @Modifying
    @Query("""
            delete from FocusSelfPause p
            where p.sessionId in (select s.id from FocusSession s where s.meetingId = :meetingId)
            """)
    void deleteOfMeeting(@Param("meetingId") UUID meetingId);
}
