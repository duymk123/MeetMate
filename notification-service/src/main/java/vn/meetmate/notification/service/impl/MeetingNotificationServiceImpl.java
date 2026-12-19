package vn.meetmate.notification.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.MeetingCancelled;
import vn.meetmate.notification.messaging.event.MeetingScheduled;
import vn.meetmate.notification.messaging.event.MeetingStarted;
import vn.meetmate.notification.messaging.event.MeetingUpdated;
import vn.meetmate.notification.repository.MeetingReminderQueries;
import vn.meetmate.notification.repository.MeetingReminderQueries.Reminder;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;
import vn.meetmate.notification.service.MeetingNotificationService;
import vn.meetmate.notification.service.NotificationWriter;
import vn.meetmate.notification.service.RecipientEmails;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static vn.meetmate.notification.service.RecipientEmails.limit;

/**
 * Consumer meeting.scheduled, meeting.updated, meeting.cancelled, meeting.started. Giờ trong thông báo và email theo
 * múi giờ của cuộc họp, chính là múi giờ nhóm lúc tạo (README DB notification, mục "Giờ trong email"). Chủ trì không
 * tự nhận thông báo về thao tác của mình.
 */
@Service
public class MeetingNotificationServiceImpl implements MeetingNotificationService {
    static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");
    /** changedFields chỉ có trường này nghĩa là chỉ thêm, bỏ người; người còn lại không cần báo. */
    static final String INVITEE_IDS = "inviteeIds";

    private final ProcessedEventClaimer claimer;
    private final NotificationWriter writer;
    private final RecipientEmails recipients;
    private final MeetingReminderQueries reminders;
    private final Clock clock;

    public MeetingNotificationServiceImpl(ProcessedEventClaimer claimer, NotificationWriter writer,
                                          RecipientEmails recipients, MeetingReminderQueries reminders, Clock clock) {
        this.claimer = claimer;
        this.writer = writer;
        this.recipients = recipients;
        this.reminders = reminders;
        this.clock = clock;
    }

    /** Liên kết mở chi tiết cuộc họp (docs/architecture/desktop.md, bảng liên kết meetmate://). */
    static String meetingLink(UUID meetingId) {
        return "meetmate://meetings/" + meetingId;
    }

    @Override
    @Transactional
    public void scheduled(MeetingScheduled event) {
        ZoneId zone = zone(event.timezone());
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String start = format(event.scheduledStartAt(), zone);
        for (UUID userId : except(event.inviteeIds(), event.hostId(), null)) {
            invite(userId, event.meetingId(), event.teamId(), event.teamName(), event.title(), event.hostName(), start,
                    event.timezone(), event.expectedDurationMinutes(), event.externalMeetingUrl(), event.messageId(),
                    now);
        }
        if (!event.startImmediately()) {
            reminders.upsert(new Reminder(event.meetingId(), event.meetingVersion(), event.teamId(), event.title(),
                    event.timezone(), event.scheduledStartAt(), event.inviteeIds()), now);
        }
    }

    @Override
    @Transactional
    public void updated(MeetingUpdated event) {
        ZoneId zone = zone(event.timezone());
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String start = format(event.scheduledStartAt(), zone);
        boolean moved = event.changedFields().contains(MeetingUpdated.SCHEDULED_START_AT)
                && event.previousScheduledStartAt() != null
                && !event.previousScheduledStartAt().equals(event.scheduledStartAt());
        for (UUID userId : except(event.addedInviteeIds(), event.hostId(), null)) {
            invite(userId, event.meetingId(), event.teamId(), event.teamName(), event.title(), null, start,
                    event.timezone(), null, null, event.messageId(), now);
        }
        for (UUID userId : except(event.removedInviteeIds(), event.hostId(), null)) {
            UUID id = writer.create(new NewNotification(userId, NotificationType.MEETING_CANCELLED,
                    limit("Bạn không còn trong cuộc họp " + event.title(), 200),
                    limit("Bạn đã được bỏ khỏi cuộc họp \"" + event.title() + "\" của nhóm " + event.teamName()
                            + " lúc " + start + ".", 500),
                    meetingLink(event.meetingId()), event.teamId(), event.meetingId(), event.messageId()), now);
            var data = emailData("Bạn không còn trong cuộc họp " + event.title(), event.title(), event.teamName(),
                    start, event.timezone(), event.meetingId());
            data.put("removed", true);
            data.put("reason", null);
            recipients.enqueueIfEnabled(userId, NotificationType.MEETING_CANCELLED, id, "meeting-cancelled", data,
                    event.messageId(), now);
        }
        if (event.changedFields().stream().anyMatch(field -> !INVITEE_IDS.equals(field))) {
            Set<UUID> others = except(event.inviteeIds(), event.hostId(), event.updatedBy());
            others.removeAll(event.addedInviteeIds());
            for (UUID userId : others) {
                changed(userId, event, start, moved, zone, now);
            }
        }
        reminders.upsert(new Reminder(event.meetingId(), event.meetingVersion(), event.teamId(), event.title(),
                event.timezone(), event.scheduledStartAt(), event.inviteeIds()), now);
    }

    @Override
    @Transactional
    public void cancelled(MeetingCancelled event) {
        ZoneId zone = zone(event.timezone());
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String start = format(event.scheduledStartAt(), zone);
        String reason = event.reason() == null || event.reason().isBlank() ? null : event.reason().strip();
        for (UUID userId : except(event.inviteeIds(), event.cancelledBy(), null)) {
            UUID id = writer.create(new NewNotification(userId, NotificationType.MEETING_CANCELLED,
                    limit("Cuộc họp đã bị hủy: " + event.title(), 200),
                    limit("Cuộc họp \"" + event.title() + "\" của nhóm " + event.teamName() + " lúc " + start
                            + " đã bị hủy." + (reason == null ? "" : " Lý do: " + reason), 500),
                    meetingLink(event.meetingId()), event.teamId(), event.meetingId(), event.messageId()), now);
            var data = emailData("Cuộc họp " + event.title() + " lúc " + start + " đã bị hủy", event.title(),
                    event.teamName(), start, event.timezone(), event.meetingId());
            data.put("removed", false);
            data.put("reason", reason);
            recipients.enqueueIfEnabled(userId, NotificationType.MEETING_CANCELLED, id, "meeting-cancelled", data,
                    event.messageId(), now);
        }
        reminders.cancel(event.meetingId(), event.meetingVersion(), now);
    }

    @Override
    @Transactional
    public void started(MeetingStarted event) {
        if (!claimer.claim(event)) return;
        reminders.cancel(event.meetingId(), event.meetingVersion(), clock.instant());
    }

    /** MEETING_SCHEDULED cho người được mời mới. hostName null khi đến từ meeting.updated (payload không có tên). */
    private void invite(UUID userId, UUID meetingId, UUID teamId, String teamName, String title, String hostName,
                        String start, String timezone, Integer durationMinutes, String externalUrl,
                        UUID sourceMessageId, Instant now) {
        String who = hostName == null ? "Bạn được mời họp" : hostName + " mời bạn họp";
        UUID id = writer.create(new NewNotification(userId, NotificationType.MEETING_SCHEDULED,
                limit("Lời mời họp: " + title, 200),
                limit(who + " \"" + title + "\" của nhóm " + teamName + " lúc " + start + ".", 500),
                meetingLink(meetingId), teamId, meetingId, sourceMessageId), now);
        var data = emailData(who + " " + title + " lúc " + start, title, teamName, start, timezone, meetingId);
        data.put("hostName", hostName);
        data.put("durationMinutes", durationMinutes);
        data.put("externalMeetingUrl", externalUrl);
        recipients.enqueueIfEnabled(userId, NotificationType.MEETING_SCHEDULED, id, "meeting-scheduled", data,
                sourceMessageId, now);
    }

    /** MEETING_UPDATED; email chỉ khi đổi giờ (08-notification.md). */
    private void changed(UUID userId, MeetingUpdated event, String start, boolean moved, ZoneId zone, Instant now) {
        String terms = event.termsChanged() ? " Điều khoản ghi âm đã đổi, bạn cần đồng ý lại trước khi vào phòng." : "";
        String body = moved
                ? "Cuộc họp \"" + event.title() + "\" của nhóm " + event.teamName() + " dời sang " + start + "."
                : "Chủ trì đã cập nhật cuộc họp \"" + event.title() + "\" của nhóm " + event.teamName() + ".";
        UUID id = writer.create(new NewNotification(userId, NotificationType.MEETING_UPDATED,
                limit("Cuộc họp đã thay đổi: " + event.title(), 200), limit(body + terms, 500),
                meetingLink(event.meetingId()), event.teamId(), event.meetingId(), event.messageId()), now);
        if (!moved) return;
        var data = emailData("Cuộc họp " + event.title() + " dời sang " + start, event.title(), event.teamName(),
                start, event.timezone(), event.meetingId());
        data.put("previousStartAt", format(event.previousScheduledStartAt(), zone));
        data.put("termsChanged", event.termsChanged());
        recipients.enqueueIfEnabled(userId, NotificationType.MEETING_UPDATED, id, "meeting-updated", data,
                event.messageId(), now);
    }

    private static Map<String, Object> emailData(String subject, String title, String teamName, String start,
                                                 String timezone, UUID meetingId) {
        var data = new LinkedHashMap<String, Object>();
        data.put("subject", limit(subject, 200));
        data.put("title", title);
        data.put("teamName", teamName);
        data.put("startAt", start);
        data.put("timezone", timezone);
        data.put("link", meetingLink(meetingId));
        return data;
    }

    /** Người nhận theo thứ tự trong payload, bỏ trùng, bỏ first và second (null thì bỏ qua). */
    private static Set<UUID> except(List<UUID> ids, UUID first, UUID second) {
        Set<UUID> result = new LinkedHashSet<>(ids);
        result.remove(first);
        if (second != null) result.remove(second);
        return result;
    }

    static String format(Instant at, ZoneId zone) {
        return TIME.withZone(zone).format(at);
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
