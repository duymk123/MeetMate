package vn.meetmate.focus.service;

import vn.meetmate.focus.messaging.event.MeetingEnded;
import vn.meetmate.focus.messaging.event.MeetingStarted;
import vn.meetmate.focus.messaging.event.ParticipantLeft;

/**
 * Phần của focus-service khi cuộc họp đổi trạng thái. Trả false khi message bị bỏ qua: đã xử lý, hoặc đến muộn hơn
 * message khác topic đã thay thế nó. Kafka chỉ giữ thứ tự trong một topic nên thứ tự giữa ba topic không chắc chắn.
 */
public interface MeetingEventService {

    /** Khóa chính sách giám sát của cuộc họp (UC-FOCUS-01 bước 4). */
    boolean meetingStarted(MeetingStarted event);

    /** Đóng phiên giám sát của người rời phòng (UC-FOCUS-02 A3). */
    boolean participantLeft(ParticipantLeft event);

    /** Đóng mọi phiên và lưu mốc kết thúc, các khoảng tạm dừng của cuộc họp. */
    boolean meetingEnded(MeetingEnded event);
}
