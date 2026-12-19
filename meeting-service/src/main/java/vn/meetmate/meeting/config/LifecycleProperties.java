package vn.meetmate.meeting.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình vòng đời cuộc họp (meetmate.lifecycle trong application.yml).
 *
 * @param maxDurationMinutes C15 V07: cuộc họp dài tối đa 4 giờ tính từ startedAt, cả thời gian PAUSED (BR-MEET-08)
 * @param autoEndBatchSize   số cuộc họp tối đa scheduler tự kết thúc mỗi lượt
 */
@ConfigurationProperties(prefix = "meetmate.lifecycle")
public record LifecycleProperties(Integer maxDurationMinutes, Integer autoEndBatchSize) {

    public LifecycleProperties {
        maxDurationMinutes = maxDurationMinutes == null ? 240 : maxDurationMinutes;
        autoEndBatchSize = autoEndBatchSize == null ? 50 : autoEndBatchSize;
    }

    /** Giá trị mặc định, dùng trong test. */
    public static LifecycleProperties defaults() {
        return new LifecycleProperties(null, null);
    }
}
