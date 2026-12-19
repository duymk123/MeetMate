package vn.meetmate.focus.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.FocusWarning;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FocusWarningRepository extends JpaRepository<FocusWarning, UUID> {

    /** Tuần tự hóa xác nhận, giải trình và xử lý trên cùng một cảnh báo. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from FocusWarning w where w.id = :id")
    Optional<FocusWarning> findByIdForUpdate(@Param("id") UUID id);

    List<FocusWarning> findByMeetingIdAndUserIdOrderByStartedAtAscIdAsc(UUID meetingId, UUID userId);
}
