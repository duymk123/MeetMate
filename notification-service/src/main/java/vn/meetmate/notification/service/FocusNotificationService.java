package vn.meetmate.notification.service;

import vn.meetmate.notification.messaging.event.FocusDisputeResolved;
import vn.meetmate.notification.messaging.event.FocusLiveStatus;
import vn.meetmate.notification.messaging.event.FocusReportReady;
import vn.meetmate.notification.messaging.event.FocusWarningDisputed;

/** Giám sát tập trung (MINH-26, UC-FOCUS-04, 05, 07, 08). */
public interface FocusNotificationService {

    /** Chỉ đẩy số người lên /topic/meetings/{id}/focus, không tạo thông báo. */
    void liveStatus(FocusLiveStatus event);

    void reportReady(FocusReportReady event);

    void warningDisputed(FocusWarningDisputed event);

    void disputeResolved(FocusDisputeResolved event);
}
