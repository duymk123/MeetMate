package vn.meetmate.meeting.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình phòng họp và điều khoản (meetmate.participation trong application.yml).
 *
 * @param heartbeatIntervalSeconds desktop gửi heartbeat theo chu kỳ này khi JOINED (OpenAPI JoinResult)
 * @param heartbeatTimeoutSeconds  quá thời gian này không có heartbeat thì chuyển LEFT (UC-MEET-05 A4)
 * @param timeoutBatchSize         số người tối đa scheduler xử lý mỗi lượt
 * @param audioRetentionDays       số ngày giữ audio ghi trong điều khoản. C13: mặc định 7, admin chỉnh 0 đến 30
 *                                 ở UC-ADM-04; meeting-service chưa đọc được giá trị admin nên lấy từ cấu hình
 * @param disputeWindowDays        C13: hạn giải trình tính từ khi báo cáo giám sát sẵn sàng
 * @param disputeReviewDays        C13: thời gian chủ trì xử lý giải trình sau hạn trên
 */
@ConfigurationProperties(prefix = "meetmate.participation")
public record ParticipationProperties(
        Integer heartbeatIntervalSeconds,
        Integer heartbeatTimeoutSeconds,
        Integer timeoutBatchSize,
        Integer audioRetentionDays,
        Integer disputeWindowDays,
        Integer disputeReviewDays) {

    public ParticipationProperties {
        heartbeatIntervalSeconds = heartbeatIntervalSeconds == null ? 30 : heartbeatIntervalSeconds;
        heartbeatTimeoutSeconds = heartbeatTimeoutSeconds == null ? 120 : heartbeatTimeoutSeconds;
        timeoutBatchSize = timeoutBatchSize == null ? 100 : timeoutBatchSize;
        audioRetentionDays = audioRetentionDays == null ? 7 : audioRetentionDays;
        disputeWindowDays = disputeWindowDays == null ? 7 : disputeWindowDays;
        disputeReviewDays = disputeReviewDays == null ? 7 : disputeReviewDays;
    }

    /** Giá trị mặc định, dùng trong test. */
    public static ParticipationProperties defaults() {
        return new ParticipationProperties(null, null, null, null, null, null);
    }
}
