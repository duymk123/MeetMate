package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.MinutesPublished;
import vn.meetmate.notification.messaging.event.ProcessingFailed;
import vn.meetmate.notification.messaging.event.ProcessingProgressed;
import vn.meetmate.notification.messaging.event.SummaryGenerated;

/** Xử lý sau họp và biên bản (MINH-22, UC-SUM-01, UC-SUM-05). */
public interface MinutesNotificationService {

    /** Chỉ đẩy PROCESSING_CHANGED lên /topic/meetings/{id}/state, không tạo thông báo. */
    void progressed(ProcessingProgressed event);

    void summaryGenerated(SummaryGenerated event);

    void processingFailed(ProcessingFailed event);

    void published(MinutesPublished event);
}
