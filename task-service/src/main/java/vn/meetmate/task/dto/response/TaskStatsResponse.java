package vn.meetmate.task.dto.response;

import vn.meetmate.task.common.StatsPeriod;

/** Thống kê công việc cho admin (UC-ADM-05). Chỉ số đếm, không có tên nhóm hay nội dung (BR-ADM-01). */
public record TaskStatsResponse(StatsPeriod period,
                                long tasksCreated,
                                long tasksFromAi,
                                long suggestionsAccepted,
                                long suggestionsRejected,
                                double completionRate) {
}
