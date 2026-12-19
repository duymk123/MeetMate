package vn.meetmate.team.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.common.LlmMode;
import vn.meetmate.team.exception.BusinessException;

import java.util.List;
import java.util.Objects;

/** Hỏi ai-service chế độ LLM admin đang bật: GET /internal/llm-modes (UC-TEAM-07, C04). */
@Component
public class AiLlmModes {
    private record LlmModeAvailability(String mode, Boolean enabled, Boolean healthy) {}

    private final RestClient ai;

    public AiLlmModes(@Qualifier("aiServiceClient") RestClient ai) {
        this.ai = ai;
    }

    /** @return true nếu admin đã bật chế độ này (UC-ADM-02); healthy chỉ là kết quả gọi thử, không chặn việc chọn */
    public boolean enabled(LlmMode mode) {
        try {
            List<LlmModeAvailability> modes = ai.get().uri("/internal/llm-modes").retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            if (modes == null) throw unavailable();
            return modes.stream().filter(Objects::nonNull)
                    .anyMatch(item -> mode.name().equals(item.mode()) && Boolean.TRUE.equals(item.enabled()));
        } catch (RestClientException error) {
            throw unavailable();
        }
    }

    private static BusinessException unavailable() {
        return new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE, "Chưa kiểm được chế độ LLM");
    }
}
