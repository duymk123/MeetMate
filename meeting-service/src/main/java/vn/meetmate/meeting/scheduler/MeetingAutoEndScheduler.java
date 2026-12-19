package vn.meetmate.meeting.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.meetmate.meeting.service.MeetingLifecycleService;

/**
 * UC-MEET-09 A1, BR-MEET-08: mỗi 30 giây tự kết thúc cuộc họp LIVE, PAUSED đã quá V07 (lý do MAX_DURATION). Chạy
 * nhiều instance vẫn an toàn vì kết thúc là cập nhật có điều kiện, chỉ một instance phát meeting.ended. Lời nhắc
 * trước 10 phút do desktop chủ trì tự làm theo autoEndAt (docs/api/README.md).
 */
@Component
public class MeetingAutoEndScheduler {
    private static final Logger log = LoggerFactory.getLogger(MeetingAutoEndScheduler.class);

    private final MeetingLifecycleService lifecycleService;

    public MeetingAutoEndScheduler(MeetingLifecycleService lifecycleService) {
        this.lifecycleService = lifecycleService;
    }

    @Scheduled(fixedDelayString = "${meetmate.lifecycle.auto-end-scan-delay-ms:30000}",
            initialDelayString = "${meetmate.lifecycle.auto-end-scan-delay-ms:30000}")
    public void endOverdueMeetings() {
        try {
            int ended = lifecycleService.endOverdueMeetings();
            if (ended > 0) {
                log.info("Auto-ended {} meetings after max duration", ended);
            }
        } catch (RuntimeException error) {
            // DB chưa sẵn sàng: bỏ lượt này, lượt sau thử lại.
            log.warn("Auto-end scan failed: {}", error.getClass().getSimpleName());
        }
    }
}
