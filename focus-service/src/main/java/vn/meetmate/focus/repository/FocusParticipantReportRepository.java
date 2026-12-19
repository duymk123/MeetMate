package vn.meetmate.focus.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.FocusParticipantReport;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FocusParticipantReportRepository extends JpaRepository<FocusParticipantReport, UUID> {

    Optional<FocusParticipantReport> findByMeetingIdAndUserId(UUID meetingId, UUID userId);

    List<FocusParticipantReport> findByMeetingId(UUID meetingId);

    @Modifying
    @Query("delete from FocusParticipantReport r where r.meetingId = :meetingId")
    void deleteOfMeeting(@Param("meetingId") UUID meetingId);

    /** Tuần tự hóa các lần tính lại báo cáo của cùng một người. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from FocusParticipantReport r where r.meetingId = :meetingId and r.userId = :userId")
    Optional<FocusParticipantReport> findForUpdate(@Param("meetingId") UUID meetingId, @Param("userId") UUID userId);
}
