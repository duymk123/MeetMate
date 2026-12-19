package vn.meetmate.focus.service;

import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.response.LiveStatusResponse;
import vn.meetmate.focus.dto.response.MeetingFocusReport;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;

import java.util.UUID;

/**
 * Phần chủ trì xem được: hai con số trong lúc họp (UC-FOCUS-04), báo cáo từng người sau khi họp (UC-FOCUS-05).
 * Người từng được giám sát nhận FORBIDDEN, người ngoài nhận NOT_FOUND. Cuộc họp tắt giám sát trả NOT_FOUND.
 */
public interface FocusReportService {

    LiveStatusResponse liveStatus(Actor actor, UUID meetingId);

    /** Đã xóa dữ liệu từng người thì FOCUS_REPORT_EXPIRED kèm anonymousSummary. */
    MeetingFocusReport report(Actor actor, UUID meetingId);

    ParticipantFocusDetail participant(Actor actor, UUID meetingId, UUID userId);
}
