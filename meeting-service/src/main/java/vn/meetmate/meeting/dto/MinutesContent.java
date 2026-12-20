package vn.meetmate.meeting.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * MinutesContent trong meeting-service-openapi.yaml, trừ actionItemIds (server tự điền từ task-service). Lưu nguyên
 * hình này vào minutes_versions.content. Nội dung biên bản không được log (P13).
 */
public record MinutesContent(@NotNull @Size(max = 1000) String overview,
                             @NotNull @Size(max = 50) List<@NotNull @Valid Topic> topics,
                             @NotNull @Size(max = 50) List<@NotNull @Valid Item> decisions,
                             @NotNull @Size(max = 50) List<@NotNull @Valid OpenIssue> openIssues) {

    public static MinutesContent empty() {
        return new MinutesContent("", List.of(), List.of(), List.of());
    }

    public record Topic(@NotBlank @Size(max = 200) String title,
                        @NotNull @Size(max = 30) List<@NotNull @Valid Item> points,
                        List<@NotNull UUID> evidence) {}

    /** Ý chính của chủ đề hoặc quyết định; evidence là id đoạn phiên âm (BR-SUM-01). */
    public record Item(@NotBlank @Size(max = 1000) String text, List<@NotNull UUID> evidence) {}

    public record OpenIssue(@NotBlank @Size(max = 1000) String text, List<@NotNull UUID> mentionedUserIds) {}

    @Override
    public String toString() {
        return "MinutesContent[topics=" + (topics == null ? 0 : topics.size()) + ", decisions="
                + (decisions == null ? 0 : decisions.size()) + "]";
    }
}
