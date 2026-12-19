package vn.meetmate.meeting.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Truy vấn SQL phức tạp của bảng meetings (mục 9.11 COMMON-ARCHITECTURE), cài ở MeetingQueriesImpl. */
public interface MeetingQueries {

    /**
     * UC-MEET-03: trang cuộc họp theo bộ lọc. Pageable có sort đã whitelist ở service (scheduledStartAt, createdAt);
     * luôn thêm id tăng dần để thứ tự ổn định giữa các trang.
     */
    Page<MeetingSummaryRow> findSummaries(MeetingListFilter filter, Pageable pageable);
}
