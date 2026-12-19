package vn.meetmate.focus.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.focus.entity.FocusSelfPause;

import java.util.List;
import java.util.UUID;

public interface FocusSelfPauseRepository extends JpaRepository<FocusSelfPause, UUID> {
    List<FocusSelfPause> findBySessionId(UUID sessionId);
}
