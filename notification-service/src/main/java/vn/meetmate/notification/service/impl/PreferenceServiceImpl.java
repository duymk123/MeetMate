package vn.meetmate.notification.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.dto.response.Preferences;
import vn.meetmate.notification.exception.BusinessException;
import vn.meetmate.notification.repository.PreferenceQueries;
import vn.meetmate.notification.repository.PreferenceQueries.Stored;
import vn.meetmate.notification.service.PreferenceService;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * MINH-34. Mặc định email theo NotificationType.emailByDefault; mặc định thông báo Windows bật cho mọi loại (người dùng
 * đồng ý khi duyệt bản luồng, 08-notification.md chưa ghi). Email TEAM_INVITED không tắt được vì người chưa có tài
 * khoản chỉ nhận lời mời qua email; CHECK của bảng cũng chặn.
 */
@Service
public class PreferenceServiceImpl implements PreferenceService {
    static final boolean OS_NOTIFICATION_BY_DEFAULT = true;

    private final PreferenceQueries preferences;
    private final Clock clock;

    public PreferenceServiceImpl(PreferenceQueries preferences, Clock clock) {
        this.preferences = preferences;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Preferences get(UUID userId) {
        return view(preferences.find(userId));
    }

    @Override
    @Transactional
    public Preferences update(UUID userId, Preferences request) {
        Set<NotificationType> seen = EnumSet.noneOf(NotificationType.class);
        for (Preferences.Item item : request.items()) {
            if (!seen.add(item.type())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "items: mỗi loại chỉ gửi một lần");
            }
            if (item.type() == NotificationType.TEAM_INVITED && !item.email()) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "items: không tắt được email TEAM_INVITED");
            }
        }
        Instant now = clock.instant();
        for (Preferences.Item item : request.items()) {
            Stored value = new Stored(item.email(), item.osNotification());
            if (value.equals(defaults(item.type()))) {
                preferences.delete(userId, item.type());
            } else {
                preferences.save(userId, item.type(), value, now);
            }
        }
        return view(preferences.find(userId));
    }

    private static Preferences view(Map<NotificationType, Stored> stored) {
        return new Preferences(Arrays.stream(NotificationType.values()).map(type -> {
            Stored value = stored.getOrDefault(type, defaults(type));
            return new Preferences.Item(type, value.email(), value.osNotification());
        }).toList());
    }

    private static Stored defaults(NotificationType type) {
        return new Stored(type.emailByDefault(), OS_NOTIFICATION_BY_DEFAULT);
    }
}
