package vn.meetmate.meeting.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.meetmate.meeting.service.ParticipationService;

/**
 * UC-MEET-05 A4: mỗi 30 giây chuyển LEFT những người quá 2 phút không gửi heartbeat. Chạy nhiều instance vẫn an
 * toàn vì mỗi người được chuyển bằng cập nhật có điều kiện, chỉ một instance phát participant.left.
 */
@Component
public class ParticipantTimeoutScheduler {
    private static final Logger log = LoggerFactory.getLogger(ParticipantTimeoutScheduler.class);

    private final ParticipationService participationService;

    public ParticipantTimeoutScheduler(ParticipationService participationService) {
        this.participationService = participationService;
    }

    @Scheduled(fixedDelayString = "${meetmate.participation.timeout-scan-delay-ms:30000}",
            initialDelayString = "${meetmate.participation.timeout-scan-delay-ms:30000}")
    public void expireStaleParticipants() {
        try {
            int expired = participationService.expireStaleParticipants();
            if (expired > 0) {
                log.info("Marked {} participants LEFT after heartbeat timeout", expired);
            }
        } catch (RuntimeException error) {
            // DB chưa sẵn sàng: bỏ lượt này, lượt sau thử lại.
            log.warn("Heartbeat timeout scan failed: {}", error.getClass().getSimpleName());
        }
    }
}
