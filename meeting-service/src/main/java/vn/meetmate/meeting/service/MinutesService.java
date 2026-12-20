package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.dto.response.MinutesVersionResponse;
import vn.meetmate.meeting.dto.response.MinutesVersionSummaryResponse;
import vn.meetmate.meeting.dto.response.MinutesViewResponse;
import vn.meetmate.meeting.dto.response.ProcessingStateResponse;

import java.util.List;
import java.util.UUID;

/**
 * Biên bản của cuộc họp (UC-SUM-02, UC-SUM-03, UC-SUM-04). Người không có quyền xem nhận 404 như cuộc họp không
 * tồn tại. Nội dung biên bản không được log (P13).
 */
public interface MinutesService {

    /** Người được mời: phiên bản mới nhất. Thành viên nhóm khác: phiên bản đã phát hành (V10). */
    MinutesViewResponse view(Actor actor, UUID meetingId);

    /** Lịch sử phiên bản, mới nhất trước; chỉ người được mời. */
    List<MinutesVersionSummaryResponse> versions(Actor actor, UUID meetingId);

    /** Một phiên bản; chỉ người được mời. */
    MinutesVersionResponse version(Actor actor, UUID meetingId, int versionNumber);

    /** Chủ trì lưu phiên bản mới nguồn HOST; baseVersionNumber phải là phiên bản mới nhất. */
    MinutesViewResponse save(Actor actor, UUID meetingId, Integer baseVersionNumber, MinutesContent content);

    /** Chủ trì phát hành phiên bản mới nhất, phát minutes.published (UC-SUM-05). */
    MinutesViewResponse publish(Actor actor, UUID meetingId, int versionNumber);

    /** Chủ trì mở lại biên bản PUBLISHED để sửa (UC-SUM-03 A2). */
    MinutesViewResponse reopen(Actor actor, UUID meetingId);

    /** Chủ trì yêu cầu ai-service tạo lại tóm tắt (UC-SUM-04). */
    ProcessingStateResponse regenerate(Actor actor, UUID meetingId, boolean reextractTasks);
}
