package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.StatsPeriod;
import vn.meetmate.meeting.dto.response.MeetingStatsResponse;

/** Thống kê cuộc họp cho admin (UC-ADM-05). */
public interface MeetingStatsService {

    MeetingStatsResponse stats(StatsPeriod period);
}
