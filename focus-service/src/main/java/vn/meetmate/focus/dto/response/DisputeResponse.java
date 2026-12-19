package vn.meetmate.focus.dto.response;

import vn.meetmate.focus.common.DisputeDecision;
import vn.meetmate.focus.entity.WarningDispute;

import java.time.Instant;

/** Giải trình của một cảnh báo (Dispute trong OpenAPI). decision là null khi chủ trì chưa xử lý. */
public record DisputeResponse(String reason, Instant submittedAt, DisputeDecision decision, String response,
                              Instant resolvedAt) {

    public static DisputeResponse from(WarningDispute dispute) {
        return new DisputeResponse(dispute.getReason(), dispute.getSubmittedAt(), dispute.getDecision(),
                dispute.getResponse(), dispute.getResolvedAt());
    }
}
