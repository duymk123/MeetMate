package vn.meetmate.team.dto.response;

import java.util.UUID;

/** MeetingDefaults (OpenAPI team-service): giá trị meeting-service chụp vào cuộc họp lúc tạo (BR-MEET-03). */
public record MeetingDefaults(UUID teamId, String teamName, String timezone, String llmMode,
                              int transcriptRetentionDays, Integer minutesRetentionDays,
                              TeamFocusPolicy focusPolicy) {
}
