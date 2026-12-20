package vn.meetmate.notification.service.impl;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.client.TeamMembers;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.MinutesPublished;
import vn.meetmate.notification.messaging.event.ProcessingFailed;
import vn.meetmate.notification.messaging.event.ProcessingProgressed;
import vn.meetmate.notification.messaging.event.SummaryGenerated;
import vn.meetmate.notification.realtime.MeetingStateMessage;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;
import vn.meetmate.notification.service.MinutesNotificationService;
import vn.meetmate.notification.service.NotificationWriter;
import vn.meetmate.notification.service.RecipientEmails;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static vn.meetmate.notification.service.RecipientEmails.limit;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.format;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.meetingLink;

/**
 * Consumer processing.progressed, summary.generated, processing.failed, minutes.published (MINH-22). Payload của
 * ai-service không có tên cuộc họp nên thông báo cho chủ trì viết chung, không gọi thêm service (người dùng đồng ý).
 * processing.failed cũng đẩy PROCESSING_CHANGED trạng thái FAILED, vì FAILED không đi qua processing.progressed.
 */
@Service
public class MinutesNotificationServiceImpl implements MinutesNotificationService {
    /** Template email chung cho các loại chỉ gửi email khi người dùng tự bật. */
    static final String NOTICE_TEMPLATE = "notification-notice";

    private final ProcessedEventClaimer claimer;
    private final NotificationWriter writer;
    private final RecipientEmails recipients;
    private final TeamMembers members;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public MinutesNotificationServiceImpl(ProcessedEventClaimer claimer, NotificationWriter writer,
                                          RecipientEmails recipients, TeamMembers members,
                                          ApplicationEventPublisher events, Clock clock) {
        this.claimer = claimer;
        this.writer = writer;
        this.recipients = recipients;
        this.members = members;
        this.events = events;
        this.clock = clock;
    }

    static String minutesLink(UUID meetingId) {
        return meetingLink(meetingId) + "/minutes";
    }

    @Override
    @Transactional
    public void progressed(ProcessingProgressed event) {
        if (!claimer.claim(event)) return;
        events.publishEvent(MeetingStateMessage.processing(event.meetingId(), event.status().name(),
                event.occurredAt()));
    }

    @Override
    @Transactional
    public void summaryGenerated(SummaryGenerated event) {
        if (!claimer.claim(event)) return;
        boolean first = event.generation() == 1;
        String title = first ? "Biên bản nháp đã sẵn sàng" : "Bản tóm tắt mới đã sẵn sàng";
        String body = first
                ? "Biên bản nháp của cuộc họp vừa kết thúc đã sẵn sàng. Bạn xem, chỉnh sửa rồi phát hành cho nhóm."
                : "Bản tóm tắt tạo lại của cuộc họp đã sẵn sàng để bạn xem.";
        notice(event.hostId(), NotificationType.MINUTES_DRAFT_READY, title, body, minutesLink(event.meetingId()),
                event.meetingId(), event.messageId(), clock.instant());
    }

    @Override
    @Transactional
    public void processingFailed(ProcessingFailed event) {
        if (!claimer.claim(event)) return;
        events.publishEvent(MeetingStateMessage.processing(event.meetingId(), "FAILED", event.occurredAt()));
        String body = failureBody(event.reason())
                + (event.retryable() ? " Bấm \"Tạo lại\" ở chi tiết cuộc họp để thử lại." : "");
        notice(event.hostId(), NotificationType.PROCESSING_FAILED, failureTitle(event.reason()), body,
                meetingLink(event.meetingId()), event.meetingId(), event.messageId(), clock.instant());
    }

    @Override
    @Transactional
    public void published(MinutesPublished event) {
        ZoneId zone = zone(event.timezone());
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String start = format(event.startedAt(), zone);
        String title = event.republished()
                ? "Biên bản đã được cập nhật: " + event.title()
                : "Biên bản đã phát hành: " + event.title();
        String body = "Biên bản cuộc họp \"" + event.title() + "\" của nhóm " + event.teamName() + " lúc " + start
                + (event.republished() ? " đã được cập nhật." : " đã được phát hành.");
        Set<UUID> notified = new LinkedHashSet<>();
        for (TeamMembers.Member member : members.list(event.teamId())) {
            // Người phát hành không tự nhận thông báo về thao tác của mình (người dùng đồng ý).
            if (member.userId().equals(event.publishedBy()) || !notified.add(member.userId())) continue;
            UUID id = writer.create(new NewNotification(member.userId(), NotificationType.MINUTES_PUBLISHED,
                    limit(title, 200), limit(body, 500), minutesLink(event.meetingId()), event.teamId(),
                    event.meetingId(), event.messageId()), now);
            var data = new LinkedHashMap<String, Object>();
            data.put("subject", limit(title, 200));
            data.put("title", event.title());
            data.put("teamName", event.teamName());
            data.put("startAt", start);
            data.put("timezone", event.timezone());
            data.put("republished", event.republished());
            data.put("versionNumber", event.versionNumber());
            // BR-NOTI-03: chỉ tóm tắt chung và quyết định, không có phiên âm hay bằng chứng.
            data.put("overview", event.overview());
            data.put("decisions", event.decisions());
            data.put("aiGenerated", event.aiGenerated());
            data.put("link", minutesLink(event.meetingId()));
            recipients.enqueueIfEnabled(member.userId(), member.email(), NotificationType.MINUTES_PUBLISHED, id,
                    "minutes-published", data, event.messageId(), now);
        }
    }

    /** Thông báo trong app cho chủ trì; email chỉ khi người đó tự bật loại này (mặc định tắt). */
    private void notice(UUID userId, NotificationType type, String title, String body, String link, UUID meetingId,
                        UUID sourceMessageId, Instant now) {
        UUID id = writer.create(new NewNotification(userId, type, limit(title, 200), limit(body, 500), link, null,
                meetingId, sourceMessageId), now);
        recipients.enqueueIfEnabled(userId, type, id, NOTICE_TEMPLATE, noticeData(title, body, link),
                sourceMessageId, now);
    }

    static Map<String, Object> noticeData(String title, String body, String link) {
        var data = new LinkedHashMap<String, Object>();
        data.put("subject", limit(title, 200));
        data.put("heading", title);
        data.put("body", body);
        data.put("link", link);
        return data;
    }

    private static String failureTitle(ProcessingFailed.Reason reason) {
        return switch (reason) {
            case INSUFFICIENT_CONTENT -> "Không đủ nội dung để tạo tóm tắt";
            case EXTRACTION_FAILED -> "Chưa trích xuất được công việc";
            case TRANSCRIPTION_FAILED -> "Phiên âm cuộc họp bị lỗi";
            case LLM_UNAVAILABLE, LLM_MODE_UNAVAILABLE -> "Chưa tạo được tóm tắt";
        };
    }

    private static String failureBody(ProcessingFailed.Reason reason) {
        return switch (reason) {
            case INSUFFICIENT_CONTENT -> "Cuộc họp có quá ít nội dung nên MeetMate không tạo tóm tắt. Biên bản rỗng đã"
                    + " được tạo để bạn tự viết.";
            case EXTRACTION_FAILED -> "MeetMate chưa trích xuất được công việc từ cuộc họp. Biên bản đã có vẫn được giữ.";
            case TRANSCRIPTION_FAILED -> "MeetMate chưa phiên âm xong cuộc họp nên chưa tạo được tóm tắt.";
            case LLM_UNAVAILABLE -> "Dịch vụ AI đang lỗi nên MeetMate chưa tạo được tóm tắt cuộc họp.";
            case LLM_MODE_UNAVAILABLE -> "Chế độ AI của cuộc họp không còn được cấu hình nên chưa tạo được tóm tắt.";
        };
    }

    /** Múi giờ IANA sai là message sai hợp đồng: vào DLQ ngay, không retry. */
    private static ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException error) {
            throw new InvalidEventException("Invalid timezone");
        }
    }
}
