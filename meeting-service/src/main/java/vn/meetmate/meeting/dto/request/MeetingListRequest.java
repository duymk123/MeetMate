package vn.meetmate.meeting.dto.request;

import org.springframework.data.domain.Sort;
import vn.meetmate.meeting.common.MeetingStatus;

import java.time.Instant;
import java.util.List;

/**
 * Tham số chung của GET /api/v1/meetings và /api/v1/meetings/me (UC-MEET-03). Service kiểm: page từ 0, size 1
 * đến 50, q tối đa 100 ký tự, from trước to, sort chỉ scheduledStartAt hoặc createdAt.
 *
 * @param statuses rỗng là mọi trạng thái
 * @param from     scheduledStartAt từ mốc này (gồm mốc)
 * @param to       scheduledStartAt trước mốc này (không gồm mốc)
 * @param q        tìm theo tiêu đề
 */
public record MeetingListRequest(List<MeetingStatus> statuses, Instant from, Instant to, String q, int page, int size,
                                 Sort sort) {
    public MeetingListRequest {
        statuses = statuses == null ? List.of() : List.copyOf(statuses);
        sort = sort == null ? Sort.unsorted() : sort;
    }
}
