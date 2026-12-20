package vn.meetmate.notification.realtime;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * sequence mới nhất đã đẩy lên /topic/meetings/{id}/focus, để bỏ focus.live-status đến muộn (docs/kafka/events.md).
 * Giữ trong bộ nhớ vì hub STOMP chạy một instance; xóa khi cuộc họp kết thúc. Khởi động lại thì mất mốc, chấp nhận
 * được vì message chỉ là gợi ý làm mới (người dùng đồng ý).
 */
@Component
public class FocusLiveSequences {
    private final Map<UUID, Long> latest = new ConcurrentHashMap<>();

    /** @return true khi sequence mới hơn bản đã đẩy và đã được ghi nhận */
    public boolean advance(UUID meetingId, long sequence) {
        boolean[] advanced = {false};
        latest.compute(meetingId, (id, current) -> {
            if (current != null && current >= sequence) return current;
            advanced[0] = true;
            return sequence;
        });
        return advanced[0];
    }

    public void forget(UUID meetingId) {
        latest.remove(meetingId);
    }
}
