package vn.meetmate.task.dto.response;

import vn.meetmate.task.common.HistoryKind;

import java.time.Instant;
import java.util.UUID;

/** TaskHistoryEntry. changedBy null khi hệ thống đổi (người phụ trách rời nhóm). */
public record TaskHistoryResponse(UUID entryId, HistoryKind kind, String field, String oldValue, String newValue,
                                  String note, PersonRef changedBy, Instant changedAt) {
}
