package vn.meetmate.team.service;

import vn.meetmate.team.common.StatsPeriod;
import vn.meetmate.team.dto.response.TeamStatsResponse;

/** Thống kê nhóm cho tab Thống kê SCR-19 (UC-ADM-05). Quyền ADMIN kiểm ở SecurityConfig. */
public interface TeamStatsService {

    TeamStatsResponse stats(StatsPeriod period);
}
