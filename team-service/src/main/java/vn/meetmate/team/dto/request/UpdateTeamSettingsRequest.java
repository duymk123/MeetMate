package vn.meetmate.team.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import vn.meetmate.team.common.LlmMode;

/**
 * UpdateTeamSettingsRequest: mọi trường bắt buộc. minutesRetentionDays phải có mặt, null nghĩa là không tự xóa (C13).
 * Giá trị thời gian lưu cho phép được kiểm ở service.
 */
public record UpdateTeamSettingsRequest(@NotNull LlmMode llmMode,
                                        @NotNull Integer transcriptRetentionDays,
                                        @JsonProperty(required = true) Integer minutesRetentionDays,
                                        @NotNull Long version) {
}
