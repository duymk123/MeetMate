package vn.meetmate.team.dto.response;

import vn.meetmate.team.common.StatsPeriod;

import java.util.Map;

/**
 * Thống kê nhóm (adminTeamStats, team-service-openapi.yaml, UC-ADM-05). totalTeams: mọi nhóm; newTeams: nhóm tạo trong
 * kỳ; averageMembers: số thành viên trung bình của mọi nhóm lúc gọi, làm tròn 1 chữ số, 0 khi chưa có nhóm. Chỉ số
 * đếm, không có tên nhóm (BR-ADM-01).
 */
public record TeamStatsResponse(StatsPeriod period, long totalTeams, long newTeams, double averageMembers,
                                Map<String, Long> llmModeCounts) {
}
