package vn.meetmate.meeting.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.meetmate.meeting.entity.MinutesVersion;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MinutesVersionRepository extends JpaRepository<MinutesVersion, UUID> {

    /** uk_minutes_versions_generation: summary.generated gửi lặp không tạo hai phiên bản. */
    boolean existsByMinutesIdAndAiGeneration(UUID minutesId, int aiGeneration);

    /** uk_minutes_versions_number. */
    Optional<MinutesVersion> findByMinutesIdAndVersionNumber(UUID minutesId, int versionNumber);

    /** Lịch sử phiên bản, mới nhất trước (UC-SUM-02 A1). */
    List<MinutesVersion> findByMinutesIdOrderByVersionNumberDesc(UUID minutesId);
}
