package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.ErrorResponse.FieldError;
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.dto.request.UpdateFocusSettingsRequest;
import vn.meetmate.focus.dto.request.UpdateFocusSettingsRequest.ThresholdInput;
import vn.meetmate.focus.dto.response.FocusSettingsResponse;
import vn.meetmate.focus.entity.AdminAuditLog;
import vn.meetmate.focus.entity.FocusSettings;
import vn.meetmate.focus.entity.Threshold;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.FocusSettingsRepository;
import vn.meetmate.focus.service.AdminAuditWriter;
import vn.meetmate.focus.service.AdminFocusSettingsService;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Cuộc họp đã bắt đầu giữ ngưỡng chép lúc nhận meeting.started; báo cáo đã tạo giữ hai hạn đã tính. Lưu ở đây chỉ ảnh
 * hưởng cuộc họp bắt đầu và báo cáo tạo sau lúc lưu.
 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AdminFocusSettingsServiceImpl implements AdminFocusSettingsService {
    /** Mỗi cặp: mức ngắn hơn, mức dài hơn. Với mỗi tín hiệu, từng ngưỡng của mức trước không lớn hơn mức sau. */
    private static final Set<SignalType> CAMERA_SIGNALS = EnumSet.of(SignalType.S2_ABSENT, SignalType.S3_NOT_LOOKING);
    private static final FocusLevel[][] ORDER = {{FocusLevel.STRICT, FocusLevel.MEDIUM},
            {FocusLevel.MEDIUM, FocusLevel.LIGHT}};

    private final FocusSettingsRepository settings;
    private final AdminAuditWriter audit;

    public AdminFocusSettingsServiceImpl(FocusSettingsRepository settings, AdminAuditWriter audit) {
        this.settings = settings;
        this.audit = audit;
    }

    @Override
    @Transactional(readOnly = true)
    public FocusSettingsResponse get() {
        return FocusSettingsResponse.of(settings.findById(FocusSettings.GLOBAL)
                .orElseThrow(() -> new IllegalStateException("focus_settings has no global row")));
    }

    @Override
    public FocusSettingsResponse update(Actor admin, UpdateFocusSettingsRequest request) {
        Map<FocusLevel, Map<SignalType, Threshold>> levels = thresholds(request.levels());
        FocusSettings current = settings.findByIdForUpdate(FocusSettings.GLOBAL)
                .orElseThrow(() -> new IllegalStateException("focus_settings has no global row"));
        if (!current.getVersion().equals(request.version())) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Focus settings changed, reload and retry");
        }
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        diffLevels(current.getLevels(), levels, before, after);
        diff("disputeWindowDays", current.getDisputeWindowDays(), request.disputeWindowDays(), before, after);
        diff("reviewWindowDays", current.getReviewWindowDays(), request.reviewWindowDays(), before, after);
        if (after.isEmpty()) {
            // Không đổi gì: không tăng version, không ghi nhật ký.
            return FocusSettingsResponse.of(current);
        }
        current.setLevels(levels);
        current.setDisputeWindowDays(request.disputeWindowDays());
        current.setReviewWindowDays(request.reviewWindowDays());
        current.setUpdatedBy(admin.userId());
        settings.flush();
        audit.write(admin.userId(), AdminAuditLog.SETTINGS_UPDATED, FocusSettings.GLOBAL, before, after);
        return FocusSettingsResponse.of(current);
    }

    /** Kiểm đủ ba mức, đủ bốn tín hiệu, mỗi ngưỡng trong khoảng cho phép và thứ tự Chặt, Vừa, Nhẹ. */
    static Map<FocusLevel, Map<SignalType, Threshold>> thresholds(
            Map<FocusLevel, Map<SignalType, ThresholdInput>> input) {
        List<FieldError> errors = new ArrayList<>();
        Map<FocusLevel, Map<SignalType, Threshold>> levels = new EnumMap<>(FocusLevel.class);
        for (FocusLevel level : FocusLevel.values()) {
            String levelPath = "levels." + level;
            Map<SignalType, ThresholdInput> signals = input.get(level);
            Map<SignalType, Threshold> parsed = new EnumMap<>(SignalType.class);
            levels.put(level, parsed);
            if (signals == null) {
                errors.add(new FieldError(levelPath, "NOT_NULL", "must not be null"));
                continue;
            }
            for (SignalType signal : SignalType.values()) {
                String path = levelPath + "." + signal;
                ThresholdInput threshold = signals.get(signal);
                if (threshold == null) {
                    errors.add(new FieldError(path, "NOT_NULL", "must not be null"));
                    continue;
                }
                Integer nudge = seconds(threshold.nudgeAfterSeconds(), MIN_SECONDS, path + ".nudgeAfterSeconds", errors);
                // S2, S3 được để 0: cảnh báo cùng lúc với nhắc (V14).
                int minWarn = CAMERA_SIGNALS.contains(signal) ? 0 : MIN_SECONDS;
                Integer warn = seconds(threshold.warnAfterSeconds(), minWarn, path + ".warnAfterSeconds", errors);
                if (nudge != null && warn != null) {
                    parsed.put(signal, new Threshold(nudge, warn));
                }
            }
        }
        for (FocusLevel[] pair : ORDER) {
            for (SignalType signal : SignalType.values()) {
                Threshold shorter = levels.get(pair[0]).get(signal);
                Threshold longer = levels.get(pair[1]).get(signal);
                if (shorter == null || longer == null) {
                    continue;
                }
                String path = "levels." + pair[0] + "." + signal;
                if (shorter.nudgeAfterSeconds() > longer.nudgeAfterSeconds()) {
                    errors.add(new FieldError(path + ".nudgeAfterSeconds", "LEVEL_ORDER",
                            "must not exceed " + pair[1]));
                }
                if (shorter.warnAfterSeconds() > longer.warnAfterSeconds()) {
                    errors.add(new FieldError(path + ".warnAfterSeconds", "LEVEL_ORDER",
                            "must not exceed " + pair[1]));
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new BusinessException(errors);
        }
        return levels;
    }

    private static Integer seconds(Integer value, int min, String path, List<FieldError> errors) {
        if (value == null) {
            errors.add(new FieldError(path, "NOT_NULL", "must not be null"));
            return null;
        }
        if (value < min) {
            errors.add(new FieldError(path, "MIN", "must be greater than or equal to " + min));
            return null;
        }
        if (value > MAX_SECONDS) {
            errors.add(new FieldError(path, "MAX", "must be less than or equal to " + MAX_SECONDS));
            return null;
        }
        return value;
    }

    /** Chỉ ghi ngưỡng đã đổi: levels.MỨC.TÍN_HIỆU. */
    private static void diffLevels(Map<FocusLevel, Map<SignalType, Threshold>> old,
                                   Map<FocusLevel, Map<SignalType, Threshold>> changed,
                                   Map<String, Object> before, Map<String, Object> after) {
        Map<FocusLevel, Map<SignalType, Threshold>> oldLevels = new EnumMap<>(FocusLevel.class);
        Map<FocusLevel, Map<SignalType, Threshold>> newLevels = new EnumMap<>(FocusLevel.class);
        changed.forEach((level, signals) -> signals.forEach((signal, threshold) -> {
            Threshold previous = old.getOrDefault(level, Map.of()).get(signal);
            if (!Objects.equals(previous, threshold)) {
                oldLevels.computeIfAbsent(level, key -> new EnumMap<>(SignalType.class)).put(signal, previous);
                newLevels.computeIfAbsent(level, key -> new EnumMap<>(SignalType.class)).put(signal, threshold);
            }
        }));
        if (!newLevels.isEmpty()) {
            before.put("levels", oldLevels);
            after.put("levels", newLevels);
        }
    }

    private static void diff(String field, int old, int changed, Map<String, Object> before,
                             Map<String, Object> after) {
        if (old != changed) {
            before.put(field, old);
            after.put(field, changed);
        }
    }
}
