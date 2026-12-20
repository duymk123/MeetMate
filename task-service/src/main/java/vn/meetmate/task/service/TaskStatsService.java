package vn.meetmate.task.service;

import vn.meetmate.task.common.StatsPeriod;
import vn.meetmate.task.dto.response.TaskStatsResponse;

/** Thống kê công việc cho admin (UC-ADM-05). */
public interface TaskStatsService {

    TaskStatsResponse stats(StatsPeriod period);
}
