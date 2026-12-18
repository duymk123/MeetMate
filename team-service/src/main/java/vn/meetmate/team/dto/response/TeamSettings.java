package vn.meetmate.team.dto.response;

/** TeamSettings của team-service-openapi.yaml. minutesRetentionDays null nghĩa là không tự xóa biên bản (C13). */
public record TeamSettings(String llmMode, int transcriptRetentionDays, Integer minutesRetentionDays, long version) {
}
