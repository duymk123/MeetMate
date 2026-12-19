package vn.meetmate.notification.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.TeamMemberInvited;
import vn.meetmate.notification.messaging.event.TeamMemberJoined;
import vn.meetmate.notification.messaging.event.TeamMemberRemoved;
import vn.meetmate.notification.repository.EmailDeliveryQueries;
import vn.meetmate.notification.repository.EmailDeliveryQueries.NewEmail;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;
import vn.meetmate.notification.repository.UserDirectoryQueries;
import vn.meetmate.notification.service.NotificationWriter;
import vn.meetmate.notification.service.RecipientEmails;
import vn.meetmate.notification.service.TeamNotificationService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static vn.meetmate.notification.service.RecipientEmails.limit;

@Service
public class TeamNotificationServiceImpl implements TeamNotificationService {
    /**
     * Payload của team-service không có múi giờ nhóm nên giờ trong email nhóm theo giờ Việt Nam
     * (docs/database/notification/README.md, mục "Giờ trong email").
     */
    static final ZoneId EMAIL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    static final DateTimeFormatter EMAIL_TIME = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy").withZone(EMAIL_ZONE);
    /** Bảng liên kết meetmate:// ở docs/architecture/desktop.md. */
    static final String TEAMS_LINK = "meetmate://teams";

    private final ProcessedEventClaimer claimer;
    private final NotificationWriter writer;
    private final EmailDeliveryQueries emails;
    private final UserDirectoryQueries directory;
    private final RecipientEmails recipients;
    private final Clock clock;

    public TeamNotificationServiceImpl(ProcessedEventClaimer claimer, NotificationWriter writer,
                                       EmailDeliveryQueries emails, UserDirectoryQueries directory,
                                       RecipientEmails recipients, Clock clock) {
        this.claimer = claimer;
        this.writer = writer;
        this.emails = emails;
        this.directory = directory;
        this.recipients = recipients;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void invited(TeamMemberInvited event) {
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String email = event.email().trim().toLowerCase(Locale.ROOT);
        Optional<UUID> user = directory.userIdByEmail(email);
        UUID notificationId = user.map(id -> writer.create(invitedNotification(id, event.teamName(),
                event.invitedByName(), event.teamId(), event.messageId()), now)).orElse(null);
        var data = new LinkedHashMap<String, Object>();
        data.put("subject", limit(event.invitedByName() + " mời bạn tham gia nhóm " + event.teamName() + " trên MeetMate", 200));
        // teamId để consumer user.registered gom lời mời theo nhóm khi người này đăng ký sau (NEN-NOTI-01).
        data.put("teamId", event.teamId().toString());
        data.put("teamName", event.teamName());
        data.put("invitedByName", event.invitedByName());
        data.put("expiresAt", EMAIL_TIME.format(event.expiresAt()));
        data.put("email", email);
        data.put("hasAccount", user.isPresent());
        data.put("link", TEAMS_LINK);
        // Email lời mời không tắt được (UC-NOTI-03); người chưa có tài khoản chỉ có email, user_id NULL.
        emails.enqueue(new NewEmail(notificationId, user.orElse(null), email, NotificationType.TEAM_INVITED,
                "team-invited", recipients.toJson(data), event.messageId()), now);
    }

    /** Thông báo TEAM_INVITED, dùng chung cho lời mời mới và lời mời chờ sẵn khi người dùng vừa đăng ký. */
    static NewNotification invitedNotification(UUID userId, String teamName, String invitedByName, UUID teamId,
                                               UUID sourceMessageId) {
        return new NewNotification(userId, NotificationType.TEAM_INVITED, limit("Lời mời vào nhóm " + teamName, 200),
                limit(invitedByName + " mời bạn tham gia nhóm " + teamName + ".", 500), TEAMS_LINK, teamId,
                sourceMessageId);
    }

    @Override
    @Transactional
    public void joined(TeamMemberJoined event) {
        // Người tạo nhóm là trưởng nhóm: không tự báo cho mình.
        if (!claimer.claim(event) || event.userId().equals(event.ownerId())) return;
        Instant now = clock.instant();
        String link = TEAMS_LINK + "/" + event.teamId();
        UUID notificationId = writer.create(new NewNotification(event.ownerId(),
                NotificationType.TEAM_MEMBER_JOINED, limit("Thành viên mới trong nhóm " + event.teamName(), 200),
                limit(event.displayName() + " đã tham gia nhóm " + event.teamName() + ".", 500), link, event.teamId(),
                event.messageId()), now);
        var data = new LinkedHashMap<String, Object>();
        data.put("subject", limit(event.displayName() + " đã tham gia nhóm " + event.teamName(), 200));
        data.put("teamName", event.teamName());
        data.put("displayName", event.displayName());
        data.put("link", link);
        recipients.enqueueIfEnabled(event.ownerId(), NotificationType.TEAM_MEMBER_JOINED, notificationId,
                "team-member-joined", data, event.messageId(), now);
    }

    @Override
    @Transactional
    public void removed(TeamMemberRemoved event) {
        if (!claimer.claim(event) || event.reason() == TeamMemberRemoved.Reason.LEFT) return;
        Instant now = clock.instant();
        UUID notificationId = writer.create(new NewNotification(event.userId(),
                NotificationType.TEAM_MEMBER_REMOVED, limit("Bạn đã bị xóa khỏi nhóm " + event.teamName(), 200),
                limit("Trưởng nhóm đã xóa bạn khỏi nhóm " + event.teamName()
                        + ". Bạn không còn xem được dữ liệu của nhóm.", 500),
                TEAMS_LINK, event.teamId(), event.messageId()), now);
        var data = new LinkedHashMap<String, Object>();
        data.put("subject", limit("Bạn đã bị xóa khỏi nhóm " + event.teamName() + " trên MeetMate", 200));
        data.put("teamName", event.teamName());
        data.put("link", TEAMS_LINK);
        recipients.enqueueIfEnabled(event.userId(), NotificationType.TEAM_MEMBER_REMOVED, notificationId,
                "team-member-removed", data, event.messageId(), now);
    }
}
