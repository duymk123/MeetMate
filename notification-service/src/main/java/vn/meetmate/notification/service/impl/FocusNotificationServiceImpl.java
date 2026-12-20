package vn.meetmate.notification.service.impl;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.FocusDisputeResolved;
import vn.meetmate.notification.messaging.event.FocusLiveStatus;
import vn.meetmate.notification.messaging.event.FocusReportReady;
import vn.meetmate.notification.messaging.event.FocusWarningDisputed;
import vn.meetmate.notification.realtime.FocusLiveStatusMessage;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;
import vn.meetmate.notification.service.FocusNotificationService;
import vn.meetmate.notification.service.NotificationWriter;
import vn.meetmate.notification.service.RecipientEmails;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static vn.meetmate.notification.service.RecipientEmails.limit;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.format;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.meetingLink;
import static vn.meetmate.notification.service.impl.MinutesNotificationServiceImpl.NOTICE_TEMPLATE;
import static vn.meetmate.notification.service.impl.MinutesNotificationServiceImpl.noticeData;
import static vn.meetmate.notification.service.impl.TaskNotificationServiceImpl.TASK_ZONE;

/**
 * Consumer focus.live-status, focus.report-ready, focus.warning-disputed, focus.dispute-resolved (MINH-26). Payload
 * focus-service không có múi giờ nhóm nên hạn giải trình, hạn xử lý theo giờ Việt Nam và ghi rõ. Người có cảnh báo
 * mở SCR-17 (focus/me), chỉ chủ trì mở báo cáo cả cuộc họp (BR-FOCUS-04). Không có tên người bị cảnh báo trên topic
 * /focus (BR-FOCUS-03).
 */
@Service
public class FocusNotificationServiceImpl implements FocusNotificationService {
    static final String MY_FOCUS_LINK = "meetmate://focus/me";

    private final ProcessedEventClaimer claimer;
    private final NotificationWriter writer;
    private final RecipientEmails recipients;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public FocusNotificationServiceImpl(ProcessedEventClaimer claimer, NotificationWriter writer,
                                        RecipientEmails recipients, ApplicationEventPublisher events, Clock clock) {
        this.claimer = claimer;
        this.writer = writer;
        this.recipients = recipients;
        this.events = events;
        this.clock = clock;
    }

    static String reportLink(UUID meetingId) {
        return meetingLink(meetingId) + "/focus-report";
    }

    @Override
    @Transactional
    public void liveStatus(FocusLiveStatus event) {
        if (!claimer.claim(event)) return;
        events.publishEvent(new FocusLiveStatusMessage.Changed(new FocusLiveStatusMessage(event.meetingId(),
                event.distractedCount(), event.monitoredCount(), event.occurredAt()), event.sequence()));
    }

    @Override
    @Transactional
    public void reportReady(FocusReportReady event) {
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String dispute = deadline(event.disputeDeadline());
        Map<UUID, Integer> warnings = new LinkedHashMap<>();
        event.participantsWithWarnings().forEach(row -> warnings.merge(row.userId(), row.warningCount(), Integer::sum));

        // Chủ trì có cảnh báo thì gộp vào một thông báo (một message tạo tối đa một thông báo mỗi loại mỗi người).
        Integer hostWarnings = warnings.remove(event.hostId());
        String hostBody = "Báo cáo tập trung của cuộc họp \"" + event.meetingTitle() + "\" đã sẵn sàng."
                + (hostWarnings == null ? "" : " Bạn có " + hostWarnings + " cảnh báo, giải trình trước " + dispute
                + ".");
        notice(event.hostId(), NotificationType.FOCUS_REPORT_READY, "Báo cáo tập trung đã sẵn sàng", hostBody,
                reportLink(event.meetingId()), event.teamId(), event.meetingId(), event.messageId(), now);

        warnings.forEach((userId, count) -> notice(userId, NotificationType.FOCUS_REPORT_READY,
                "Bạn có " + count + " cảnh báo tập trung",
                "Bạn có " + count + " cảnh báo trong cuộc họp \"" + event.meetingTitle() + "\", giải trình trước "
                        + dispute + ".",
                MY_FOCUS_LINK, event.teamId(), event.meetingId(), event.messageId(), now));
    }

    @Override
    @Transactional
    public void warningDisputed(FocusWarningDisputed event) {
        if (!claimer.claim(event)) return;
        notice(event.hostId(), NotificationType.FOCUS_DISPUTE_SUBMITTED, "Có giải trình mới cần xử lý",
                event.displayName() + " đã giải trình một cảnh báo trong cuộc họp \"" + event.meetingTitle()
                        + "\". Hạn xử lý " + deadline(event.reviewDeadline()) + ".",
                reportLink(event.meetingId()), null, event.meetingId(), event.messageId(), clock.instant());
    }

    @Override
    @Transactional
    public void disputeResolved(FocusDisputeResolved event) {
        if (!claimer.claim(event)) return;
        boolean dismissed = event.decision() == FocusDisputeResolved.Decision.DISMISSED;
        String body = dismissed
                ? "Chủ trì đã chấp nhận giải trình của bạn trong cuộc họp \"" + event.meetingTitle()
                        + "\". Cảnh báo được gỡ khỏi báo cáo."
                : "Chủ trì giữ nguyên cảnh báo của bạn trong cuộc họp \"" + event.meetingTitle() + "\".";
        notice(event.userId(), NotificationType.FOCUS_DISPUTE_RESOLVED, "Giải trình của bạn đã được xử lý", body,
                MY_FOCUS_LINK, null, event.meetingId(), event.messageId(), clock.instant());
    }

    /** Thông báo trong app; email chỉ khi người nhận tự bật loại này (cả bốn loại mặc định tắt). */
    private void notice(UUID userId, NotificationType type, String title, String body, String link, UUID teamId,
                        UUID meetingId, UUID sourceMessageId, Instant now) {
        UUID id = writer.create(new NewNotification(userId, type, limit(title, 200), limit(body, 500), link, teamId,
                meetingId, sourceMessageId), now);
        recipients.enqueueIfEnabled(userId, type, id, NOTICE_TEMPLATE, noticeData(title, body, link),
                sourceMessageId, now);
    }

    private static String deadline(Instant at) {
        return format(at, TASK_ZONE) + " (giờ Việt Nam)";
    }
}
