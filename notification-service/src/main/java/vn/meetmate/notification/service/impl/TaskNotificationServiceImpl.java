package vn.meetmate.notification.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.TaskAssigned;
import vn.meetmate.notification.messaging.event.TaskDue;
import vn.meetmate.notification.messaging.event.TaskStatusChanged;
import vn.meetmate.notification.messaging.event.TasksSuggested;
import vn.meetmate.notification.messaging.event.TasksUnassigned;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;
import vn.meetmate.notification.repository.UserDirectoryQueries;
import vn.meetmate.notification.service.NotificationWriter;
import vn.meetmate.notification.service.RecipientEmails;
import vn.meetmate.notification.service.TaskNotificationService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.stream.Collectors;

import static vn.meetmate.notification.service.RecipientEmails.limit;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.format;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.meetingLink;
import static vn.meetmate.notification.service.impl.MeetingNotificationServiceImpl.zone;
import static vn.meetmate.notification.service.impl.MinutesNotificationServiceImpl.NOTICE_TEMPLATE;
import static vn.meetmate.notification.service.impl.MinutesNotificationServiceImpl.noticeData;

/**
 * Consumer tasks.suggested, tasks.unassigned, task.assigned, task.status-changed (MINH-23). Payload task-service không có
 * múi giờ nhóm nên hạn việc định dạng theo giờ Việt Nam và ghi rõ (README DB notification, mục "Giờ trong email").
 * Người thao tác không tự nhận thông báo về việc mình làm. Báo hủy việc dùng loại TASK_ASSIGNED, chỉ trong app.
 * task.due-soon, task.overdue (MINH-32) có timezone của nhóm nên hạn định dạng theo múi giờ đó.
 */
@Service
public class TaskNotificationServiceImpl implements TaskNotificationService {
    static final ZoneId TASK_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ProcessedEventClaimer claimer;
    private final NotificationWriter writer;
    private final RecipientEmails recipients;
    private final UserDirectoryQueries directory;
    private final Clock clock;

    public TaskNotificationServiceImpl(ProcessedEventClaimer claimer, NotificationWriter writer,
                                       RecipientEmails recipients, UserDirectoryQueries directory, Clock clock) {
        this.claimer = claimer;
        this.writer = writer;
        this.recipients = recipients;
        this.directory = directory;
        this.clock = clock;
    }

    static String taskLink(UUID taskId) {
        return "meetmate://tasks/" + taskId;
    }

    @Override
    @Transactional
    public void suggested(TasksSuggested event) {
        if (!claimer.claim(event) || event.suggestedCount() == 0) return;
        Instant now = clock.instant();
        String title = "Có " + event.suggestedCount() + " việc gợi ý chờ duyệt";
        String body = "Cuộc họp \"" + event.meetingTitle() + "\" có " + event.suggestedCount()
                + " việc AI gợi ý đang chờ bạn duyệt."
                + (event.replacedCount() > 0 ? " " + event.replacedCount() + " việc gợi ý cũ đã được thay." : "");
        String link = meetingLink(event.meetingId()) + "/task-suggestions";
        UUID id = writer.create(new NewNotification(event.hostId(), NotificationType.TASKS_SUGGESTED,
                limit(title, 200), limit(body, 500), link, event.teamId(), event.meetingId(), event.messageId()), now);
        recipients.enqueueIfEnabled(event.hostId(), NotificationType.TASKS_SUGGESTED, id, NOTICE_TEMPLATE,
                noticeData(title, body, link), event.messageId(), now);
    }

    @Override
    @Transactional
    public void unassigned(TasksUnassigned event) {
        if (!claimer.claim(event) || event.tasks().isEmpty()) return;
        String name = directory.displayName(event.userId()).orElse("Một thành viên");
        String titles = event.tasks().stream().map(task -> "\"" + task.title() + "\"")
                .collect(Collectors.joining(", "));
        // 08-notification.md: TEAM_MEMBER_REMOVED chỉ gửi email cho người bị xóa, trưởng nhóm chỉ nhận trong app.
        writer.create(new NewNotification(event.ownerId(), NotificationType.TEAM_MEMBER_REMOVED,
                limit(event.tasks().size() + " việc vừa mất người phụ trách", 200),
                limit(name + " đã rời nhóm. Các việc không còn người phụ trách: " + titles + ".", 500),
                "meetmate://teams", event.teamId(), event.messageId()), clock.instant());
    }

    @Override
    @Transactional
    public void assigned(TaskAssigned event) {
        if (!claimer.claim(event)) return;
        // tasks.unassigned đã báo trưởng nhóm (docs/kafka/events.md).
        if (event.reason() == TaskAssigned.Reason.MEMBER_REMOVED) return;
        Instant now = clock.instant();
        UUID assignee = event.assigneeId();
        if (assignee != null && !assignee.equals(event.assignedBy())) {
            String due = due(event.dueAt());
            String title = "Bạn được giao việc: " + event.title();
            String body = "Bạn phụ trách việc \"" + event.title() + "\", " + (due == null ? "không có hạn" : "hạn " + due)
                    + "." + (event.meetingId() == null ? "" : " Việc được giao từ một cuộc họp của nhóm.");
            UUID id = writer.create(task(assignee, NotificationType.TASK_ASSIGNED, title, body, event.taskId(),
                    event.teamId(), event.meetingId(), event.messageId()), now);
            var data = new LinkedHashMap<String, Object>();
            data.put("subject", limit(title, 200));
            data.put("title", event.title());
            data.put("dueAt", due);
            data.put("fromMeeting", event.meetingId() != null);
            data.put("link", taskLink(event.taskId()));
            recipients.enqueueIfEnabled(assignee, NotificationType.TASK_ASSIGNED, id, "task-assigned", data,
                    event.messageId(), now);
        }
        UUID previous = event.previousAssigneeId();
        if (previous != null && !previous.equals(event.assignedBy()) && !previous.equals(assignee)) {
            boolean moved = assignee != null;
            String title = (moved ? "Việc đã được chuyển cho người khác: " : "Bạn không còn phụ trách việc: ")
                    + event.title();
            String body = moved
                    ? "Việc \"" + event.title() + "\" đã được chuyển cho người khác phụ trách."
                    : "Việc \"" + event.title() + "\" không còn do bạn phụ trách.";
            // Người cũ chỉ nhận trong app (08-notification.md: email chỉ cho người mới).
            writer.create(task(previous, NotificationType.TASK_ASSIGNED, title, body, event.taskId(), event.teamId(),
                    event.meetingId(), event.messageId()), now);
        }
    }

    @Override
    @Transactional
    public void statusChanged(TaskStatusChanged event) {
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        switch (event.toStatus()) {
            case DONE -> {
                UUID owner = event.meetingHostId() != null ? event.meetingHostId() : event.createdBy();
                if (owner == null || owner.equals(event.changedBy())) return;
                String title = "Việc đã hoàn thành: " + event.title();
                String body = "Việc \"" + event.title() + "\" đã được đánh dấu hoàn thành.";
                UUID id = writer.create(task(owner, NotificationType.TASK_DONE, title, body, event.taskId(),
                        event.teamId(), event.meetingId(), event.messageId()), now);
                recipients.enqueueIfEnabled(owner, NotificationType.TASK_DONE, id, NOTICE_TEMPLATE,
                        noticeData(title, body, taskLink(event.taskId())), event.messageId(), now);
            }
            case CANCELLED -> {
                UUID assignee = event.assigneeId();
                if (assignee == null || assignee.equals(event.changedBy())) return;
                String reason = event.reason() == null || event.reason().isBlank() ? null : event.reason().strip();
                // UC-TASK-05 A2, người dùng đồng ý dùng TASK_ASSIGNED và chỉ báo trong app.
                writer.create(task(assignee, NotificationType.TASK_ASSIGNED, "Việc đã bị hủy: " + event.title(),
                        "Việc \"" + event.title() + "\" bạn phụ trách đã bị hủy."
                                + (reason == null ? "" : " Lý do: " + reason),
                        event.taskId(), event.teamId(), event.meetingId(), event.messageId()), now);
            }
            default -> {
                // Các chuyển khác không tạo thông báo (docs/kafka/events.md).
            }
        }
    }

    @Override
    @Transactional
    public void dueSoon(TaskDue event) {
        String due = format(event.dueAt(), zone(event.timezone()));
        if (!claimer.claim(event)) return;
        notifyDue(event, event.assigneeId(), NotificationType.TASK_DUE_SOON, "task-due-soon",
                "Sắp đến hạn: " + event.title(),
                "Việc \"" + event.title() + "\" bạn phụ trách đến hạn lúc " + due + ".", due, true);
    }

    @Override
    @Transactional
    public void overdue(TaskDue event) {
        String due = format(event.dueAt(), zone(event.timezone()));
        if (!claimer.claim(event)) return;
        UUID assignee = event.assigneeId();
        notifyDue(event, assignee, NotificationType.TASK_OVERDUE, "task-overdue", "Đã quá hạn: " + event.title(),
                "Việc \"" + event.title() + "\" bạn phụ trách đã quá hạn (hạn " + due + ").", due, true);
        // UC-TASK-07 bước 4: báo thêm chủ trì cuộc họp nguồn, không có thì người tạo việc; trùng người phụ trách thì bỏ.
        UUID owner = event.meetingHostId() != null ? event.meetingHostId() : event.createdBy();
        if (owner != null && !owner.equals(assignee)) {
            notifyDue(event, owner, NotificationType.TASK_OVERDUE, "task-overdue", "Việc quá hạn: " + event.title(),
                    "Việc \"" + event.title() + "\" đã quá hạn (hạn " + due + ") mà chưa hoàn thành.", due, false);
        }
    }

    /** Thông báo trong app và email theo tùy chọn; assignee cho template biết người nhận là người phụ trách. */
    private void notifyDue(TaskDue event, UUID userId, NotificationType type, String template, String title,
                           String body, String due, boolean assignee) {
        Instant now = clock.instant();
        UUID id = writer.create(task(userId, type, title, body, event.taskId(), event.teamId(), event.meetingId(),
                event.messageId()), now);
        var data = new LinkedHashMap<String, Object>();
        data.put("subject", limit(title, 200));
        data.put("title", event.title());
        data.put("dueAt", due);
        data.put("assignee", assignee);
        data.put("link", taskLink(event.taskId()));
        recipients.enqueueIfEnabled(userId, type, id, template, data, event.messageId(), now);
    }

    private static NewNotification task(UUID userId, NotificationType type, String title, String body, UUID taskId,
                                        UUID teamId, UUID meetingId, UUID sourceMessageId) {
        return new NewNotification(userId, type, limit(title, 200), limit(body, 500), taskLink(taskId), teamId,
                meetingId, taskId, sourceMessageId);
    }

    /** null khi việc không có hạn. */
    static String due(Instant dueAt) {
        return dueAt == null ? null : format(dueAt, TASK_ZONE) + " (giờ Việt Nam)";
    }
}
