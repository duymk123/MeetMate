package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.meeting.entity.MinutesVersion;

import java.util.UUID;

public interface MinutesVersionRepository extends JpaRepository<MinutesVersion, UUID> {

    /** uk_minutes_versions_generation: summary.generated gửi lặp không tạo hai phiên bản. */
    boolean existsByMinutesIdAndAiGeneration(UUID minutesId, int aiGeneration);
}
