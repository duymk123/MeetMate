package vn.meetmate.focus.dto.request;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import vn.meetmate.focus.common.AppCategory;
import vn.meetmate.focus.common.SignalType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Body của POST /focus/sessions/{sessionId}/warnings (UC-FOCUS-04). Chỉ có mã tín hiệu, nhóm và khóa mục danh mục.
 * Trường lạ bị từ chối, để bản desktop lỡ gửi tên cửa sổ hay tên tiến trình là lộ ngay lúc chạy thử (BR-FOCUS-01).
 *
 * @param startedAt lúc tín hiệu bắt đầu, không phải lúc vượt ngưỡng
 * @param endedAt   có khi gửi muộn sau mất mạng và tín hiệu đã hết
 * @param unknown   tên các trường lạ; luôn rỗng khi tạo được request
 */
public record RaiseWarningRequest(@NotNull UUID clientEventId,
                                  @NotNull SignalType signal,
                                  AppCategory appCategory,
                                  @Pattern(regexp = "[a-z0-9-]{2,50}") String catalogItemKey,
                                  @NotNull Instant startedAt,
                                  Instant endedAt,
                                  @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal confidence,
                                  @JsonAnySetter Map<String, Object> unknown) {
    public RaiseWarningRequest {
        if (unknown != null && !unknown.isEmpty()) {
            // Không đưa tên hay giá trị vào thông báo lỗi: có thể là tiêu đề cửa sổ.
            throw new IllegalArgumentException("Unknown property");
        }
        unknown = Map.of();
    }
}
