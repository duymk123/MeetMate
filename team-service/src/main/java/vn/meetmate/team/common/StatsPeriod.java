package vn.meetmate.team.common;

import com.fasterxml.jackson.annotation.JsonValue;
import vn.meetmate.team.exception.BusinessException;

import java.time.Duration;
import java.time.Instant;

/** Khoảng thời gian của thống kê admin (UC-ADM-05): 7d, 30d, 90d tính lùi từ lúc gọi. Cùng cách với task-service. */
public enum StatsPeriod {
    DAYS_7("7d", 7),
    DAYS_30("30d", 30),
    DAYS_90("90d", 90);

    private final String value;
    private final int days;

    StatsPeriod(String value, int days) {
        this.value = value;
        this.days = days;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public Instant since(Instant now) {
        return now.minus(Duration.ofDays(days));
    }

    public static StatsPeriod parse(String value) {
        for (StatsPeriod period : values()) {
            if (period.value.equals(value)) {
                return period;
            }
        }
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "period: must be 7d, 30d or 90d");
    }
}
