package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.StatsPeriod;

import java.util.Map;

/** MeetingStats (UC-ADM-05). Chỉ số đếm, không có tên nhóm hay nội dung (BR-ADM-01). */
public record MeetingStatsResponse(StatsPeriod period,
                                   long meetingsHeld,
                                   long totalMinutes,
                                   long importedMeetings,
                                   long minutesPublished,
                                   Map<String, Long> byCaptureMode,
                                   Map<String, Long> byStatus) {
}
