package vn.meetmate.focus.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.MeetingFocusPolicy;

import java.util.Optional;
import java.util.UUID;

public interface MeetingFocusPolicyRepository extends JpaRepository<MeetingFocusPolicy, UUID> {

    /**
     * Khóa dòng chính sách là khóa của cả cuộc họp: mở, tạm dừng, đóng phiên và các sự kiện họp đều lấy khóa này
     * trước, nên hai con số của focus.live-status và live_sequence không bị hai transaction tính chồng lên nhau.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from MeetingFocusPolicy p where p.meetingId = :meetingId")
    Optional<MeetingFocusPolicy> findByIdForUpdate(@Param("meetingId") UUID meetingId);
}
