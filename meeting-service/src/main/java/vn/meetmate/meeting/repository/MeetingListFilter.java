package vn.meetmate.meeting.repository;

import vn.meetmate.meeting.common.MeetingStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Điều kiện lọc danh sách cuộc họp (UC-MEET-03). Service đã kiểm tham số trước khi tạo.
 *
 * @param viewerId           người gọi, lấy từ JWT
 * @param teamId             null là mọi nhóm (/meetings/me)
 * @param includeMinutesOnly thêm cuộc họp ENDED có biên bản đã phát hành mà người gọi không được mời (V10); chỉ
 *                           bật khi đã kiểm người gọi là thành viên của teamId
 * @param statuses           rỗng là mọi trạng thái
 * @param from               scheduled_start_at từ mốc này (gồm mốc), null là không lọc
 * @param to                 scheduled_start_at trước mốc này (không gồm mốc), null là không lọc
 * @param titleQuery         chuỗi con của tiêu đề, null là không lọc
 */
public record MeetingListFilter(UUID viewerId, UUID teamId, boolean includeMinutesOnly, List<MeetingStatus> statuses,
                                Instant from, Instant to, String titleQuery) {
    public MeetingListFilter {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
    }
}
