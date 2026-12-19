package vn.meetmate.focus.service;

import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.RaiseWarningRequest;
import vn.meetmate.focus.dto.response.WarningResponse;

import java.time.Instant;
import java.util.UUID;

/** Nhận cảnh báo từ desktop của người gọi (UC-FOCUS-04). Phiên, cảnh báo của người khác trả NOT_FOUND. */
public interface FocusWarningService {

    /** @param created false khi trả lại cảnh báo đã có của cùng clientEventId */
    record Raised(boolean created, WarningResponse warning) {
    }

    Raised raise(Actor actor, UUID sessionId, RaiseWarningRequest request);

    /** A1: tín hiệu đã hết. Đặt mốc một lần; mốc do server đặt lúc đóng phiên được báo lại sớm hơn. */
    WarningResponse end(Actor actor, UUID warningId, Instant endedAt);
}
