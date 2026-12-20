package vn.meetmate.task.service;

import vn.meetmate.task.common.Actor;
import vn.meetmate.task.dto.request.ReviewSuggestionsRequest;
import vn.meetmate.task.dto.response.ReviewSuggestionsResponse;
import vn.meetmate.task.dto.response.SuggestionListResponse;

import java.util.UUID;

/** UC-TASK-02: xem và duyệt việc AI gợi ý. Chỉ chủ trì cuộc họp nguồn và trưởng nhóm (BR-TASK-05). */
public interface SuggestionService {

    /** Có meetingId thì theo cuộc họp (SCR-14); chỉ có teamId thì mọi cuộc họp người gọi được duyệt. */
    SuggestionListResponse list(Actor actor, UUID meetingId, UUID teamId, boolean includeRejected);

    /** Mỗi quyết định một transaction; việc lỗi không làm hỏng việc khác. */
    ReviewSuggestionsResponse review(Actor actor, ReviewSuggestionsRequest request);
}
