package vn.meetmate.notification.repository;

import vn.meetmate.notification.entity.ProcessedEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, UUID> {

    /** Trả 1 khi claim được, 0 khi messageId đã xử lý. Không ném lỗi trùng khóa nên transaction không bị rollback. */
    @Modifying
    @Query(value = "INSERT IGNORE INTO processed_events (id, event_type, processed_at) VALUES (:id, :eventType, :at)",
            nativeQuery = true)
    int claim(@Param("id") String id, @Param("eventType") String eventType, @Param("at") Instant at);
}
