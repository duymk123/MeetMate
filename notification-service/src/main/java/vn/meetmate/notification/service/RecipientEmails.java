package vn.meetmate.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.repository.EmailDeliveryQueries;
import vn.meetmate.notification.repository.EmailDeliveryQueries.NewEmail;
import vn.meetmate.notification.repository.NotificationQueries;
import vn.meetmate.notification.repository.UserDirectoryQueries;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Xếp email vào email_deliveries theo tùy chọn của người nhận (UC-NOTI-03). Email lấy từ user_directory, thiếu thì
 * hỏi auth-service rồi lưu lại; auth-service không trả lời thì SERVICE_UNAVAILABLE để consumer retry.
 */
@Component
public class RecipientEmails {
    private final NotificationQueries notifications;
    private final EmailDeliveryQueries emails;
    private final UserDirectoryQueries directory;
    private final UserProfiles profiles;
    private final ObjectMapper json;

    public RecipientEmails(NotificationQueries notifications, EmailDeliveryQueries emails,
                           UserDirectoryQueries directory, UserProfiles profiles, ObjectMapper json) {
        this.notifications = notifications;
        this.emails = emails;
        this.directory = directory;
        this.profiles = profiles;
        this.json = json;
    }

    public boolean wants(UUID userId, NotificationType type) {
        return notifications.emailPreference(userId, type).orElse(type.emailByDefault());
    }

    /** Gửi email khi người nhận chưa tắt loại này. auth-service không còn người này thì chỉ bỏ email. */
    public void enqueueIfEnabled(UUID userId, NotificationType type, UUID notificationId, String template,
                                 Map<String, Object> data, UUID sourceMessageId, Instant now) {
        if (!wants(userId, type)) return;
        email(userId, now).ifPresent(address -> emails.enqueue(new NewEmail(notificationId, userId, address, type,
                template, toJson(data), sourceMessageId), now));
    }

    /** Như enqueueIfEnabled nhưng địa chỉ đã biết (ví dụ lấy từ team-service), không tra lại danh bạ. */
    public void enqueueIfEnabled(UUID userId, String address, NotificationType type, UUID notificationId,
                                 String template, Map<String, Object> data, UUID sourceMessageId, Instant now) {
        if (address == null || address.isBlank() || !wants(userId, type)) return;
        emails.enqueue(new NewEmail(notificationId, userId, address.trim().toLowerCase(Locale.ROOT), type, template,
                toJson(data), sourceMessageId), now);
    }

    /** Email người nhận: user_directory trước, thiếu thì hỏi auth-service rồi lưu lại. */
    public Optional<String> email(UUID userId, Instant now) {
        Optional<String> cached = directory.email(userId);
        if (cached.isPresent()) return cached;
        return profiles.find(userId).map(profile -> {
            String address = profile.email().trim().toLowerCase(Locale.ROOT);
            directory.saveIfAbsent(userId, address, limit(profile.displayName(), 50), now);
            return address;
        });
    }

    public String toJson(Map<String, Object> data) {
        try {
            return json.writeValueAsString(data);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Không ghi được template_data", error);
        }
    }

    /** Cắt chuỗi về tối đa max ký tự, thêm dấu ba chấm khi bị cắt. */
    public static String limit(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
