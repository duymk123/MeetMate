package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.FocusSelfPause;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FocusSelfPauseRepository extends JpaRepository<FocusSelfPause, UUID> {
    List<FocusSelfPause> findBySessionId(UUID sessionId);

    /** Khoảng tự tạm dừng đang mở; mỗi phiên tối đa một (uk_focus_self_pauses_open). */
    Optional<FocusSelfPause> findBySessionIdAndResumedAtIsNull(UUID sessionId);
}
