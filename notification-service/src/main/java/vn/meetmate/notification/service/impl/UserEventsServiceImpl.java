package vn.meetmate.notification.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.messaging.ProcessedEventClaimer;
import vn.meetmate.notification.messaging.event.UserRegistered;
import vn.meetmate.notification.repository.EmailDeliveryQueries;
import vn.meetmate.notification.repository.EmailDeliveryQueries.PendingInvitation;
import vn.meetmate.notification.repository.UserDirectoryQueries;
import vn.meetmate.notification.service.NotificationWriter;
import vn.meetmate.notification.service.UserEventsService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static vn.meetmate.notification.service.RecipientEmails.limit;

/**
 * NEN-NOTI-01. Lời mời tới email chưa có tài khoản chỉ có email_deliveries với user_id NULL (README DB notification).
 * Khi người đó đăng ký, mỗi nhóm có lời mời trong 7 ngày gần nhất (V05) được một thông báo TEAM_INVITED, lấy theo
 * lời mời mới nhất. notification-service không biết lời mời đã bị thu hồi; thông báo dẫn tới SCR-05, nơi chỉ hiện
 * lời mời còn hiệu lực từ team-service.
 */
@Service
public class UserEventsServiceImpl implements UserEventsService {
    static final Duration INVITATION_VALIDITY = Duration.ofDays(7);
    /** Cột user_directory.display_name. */
    private static final int DISPLAY_NAME_MAX = 50;

    private final ProcessedEventClaimer claimer;
    private final UserDirectoryQueries directory;
    private final EmailDeliveryQueries emails;
    private final NotificationWriter writer;
    private final ObjectMapper json;
    private final Clock clock;

    public UserEventsServiceImpl(ProcessedEventClaimer claimer, UserDirectoryQueries directory,
                                 EmailDeliveryQueries emails, NotificationWriter writer, ObjectMapper json,
                                 Clock clock) {
        this.claimer = claimer;
        this.directory = directory;
        this.emails = emails;
        this.writer = writer;
        this.json = json;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void registered(UserRegistered event) {
        if (!claimer.claim(event)) return;
        Instant now = clock.instant();
        String email = event.email().trim().toLowerCase(Locale.ROOT);
        directory.upsert(event.userId(), email, limit(event.displayName(), DISPLAY_NAME_MAX), now);
        Set<String> teams = new HashSet<>();
        for (PendingInvitation invitation : emails.pendingInvitations(email, now.minus(INVITATION_VALIDITY))) {
            JsonNode data = read(invitation.templateData());
            String teamName = data.path("teamName").asText("");
            String invitedByName = data.path("invitedByName").asText("");
            if (teamName.isEmpty() || invitedByName.isEmpty()) continue;
            String teamId = data.path("teamId").asText("");
            // Danh sách mới nhất trước: lời mời gửi lại của cùng nhóm chỉ sinh một thông báo.
            if (!teams.add(teamId.isEmpty() ? "name:" + teamName : teamId)) continue;
            writer.createIfAbsent(TeamNotificationServiceImpl.invitedNotification(event.userId(), teamName,
                    invitedByName, teamId.isEmpty() ? null : UUID.fromString(teamId), invitation.sourceMessageId()),
                    now);
        }
    }

    private JsonNode read(String templateData) {
        try {
            return json.readTree(templateData);
        } catch (JsonProcessingException error) {
            return json.createObjectNode();
        }
    }
}
