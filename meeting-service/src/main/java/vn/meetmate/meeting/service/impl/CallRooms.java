package vn.meetmate.meeting.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.meetmate.meeting.client.LiveKitClient;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.entity.Meeting;

import java.time.Duration;
import java.util.UUID;

/**
 * Dọn phòng gọi LiveKit khi cuộc họp kết thúc, bị hủy, thôi gọi trong MeetMate hoặc có người bị xóa (C18). Chạy sau khi
 * transaction commit và ở luồng nền: rollback thì không ai bị ngắt nhầm, LiveKit chậm cũng không giữ người bấm nút.
 * Hỏng cả ba lần thì chỉ ghi log: desktop tự ngắt khi nhận trạng thái mới, và LiveKit tự đóng phòng trống.
 */
@Component
public class CallRooms {
    private static final Logger log = LoggerFactory.getLogger(CallRooms.class);
    private static final int ATTEMPTS = 3;

    private final LiveKitClient liveKit;
    private final TaskExecutor executor;
    private final Duration retryDelay;

    @Autowired
    public CallRooms(LiveKitClient liveKit, @Qualifier("applicationTaskExecutor") TaskExecutor executor) {
        this(liveKit, executor, Duration.ofSeconds(1));
    }

    CallRooms(LiveKitClient liveKit, TaskExecutor executor, Duration retryDelay) {
        this.liveKit = liveKit;
        this.executor = executor;
        this.retryDelay = retryDelay;
    }

    /** Ngắt mọi người khỏi cuộc gọi của cuộc họp. Cuộc họp họp ngoài thì không làm gì. */
    void close(Meeting meeting) {
        if (meeting.getCallMode() == CallMode.IN_APP) {
            close(meeting.getId());
        }
    }

    /** Như trên, dùng khi cuộc họp vừa đổi từ IN_APP sang EXTERNAL. */
    void close(UUID meetingId) {
        afterCommit("close room", meetingId, () -> liveKit.deleteRoom(meetingId));
    }

    /** Ngắt một người vừa bị bỏ khỏi cuộc họp. */
    void remove(Meeting meeting, UUID userId) {
        if (meeting.getCallMode() != CallMode.IN_APP) {
            return;
        }
        UUID meetingId = meeting.getId();
        afterCommit("remove participant", meetingId, () -> liveKit.removeParticipant(meetingId, userId));
    }

    private void afterCommit(String what, UUID meetingId, Runnable call) {
        if (!liveKit.configured()) {
            return;
        }
        Runnable task = () -> executor.execute(() -> attempt(what, meetingId, call));
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            task.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                task.run();
            }
        });
    }

    private void attempt(String what, UUID meetingId, Runnable call) {
        for (int attempt = 1; ; attempt++) {
            try {
                call.run();
                return;
            } catch (RuntimeException error) {
                if (attempt == ATTEMPTS) {
                    log.warn("LiveKit: cannot {} of meeting {}: {}", what, meetingId, error.getClass().getSimpleName());
                    return;
                }
            }
            try {
                Thread.sleep(retryDelay.multipliedBy(attempt).toMillis());
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
