package vn.meetmate.focus.dto.response;

import java.time.Instant;
import java.util.UUID;

/** Hai con số chủ trì thấy trong lúc họp (LiveStatus trong OpenAPI). Không có ai là ai (BR-FOCUS-03). */
public record LiveStatusResponse(UUID meetingId, long distractedCount, long monitoredCount, Instant updatedAt) {
}
