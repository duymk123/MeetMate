package vn.meetmate.focus.repository;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.meetmate.focus.entity.FocusReport;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface FocusReportRepository extends JpaRepository<FocusReport, UUID> {

    /** Cuộc họp đã hết hạn xử lý giải trình mà dữ liệu từng người chưa xóa, hết hạn trước đứng trước. */
    @Query("""
            select r.meetingId from FocusReport r
            where r.purgedAt is null and r.reviewDeadline <= :now order by r.reviewDeadline
            """)
    List<UUID> findDueForPurge(@Param("now") Instant now, Limit limit);
}
