package vn.meetmate.focus.service;

import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.dto.request.OpenSessionRequest;
import vn.meetmate.focus.dto.response.FocusSessionBundle;
import vn.meetmate.focus.dto.response.FocusSessionResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Phiên giám sát của người gọi (UC-FOCUS-02). Phiên của người khác trả NOT_FOUND như không tồn tại. */
public interface FocusSessionService {

    /** @param created false khi trả lại phiên đang mở hoặc mở lại phiên đã đóng */
    record Opened(boolean created, FocusSessionBundle bundle) {
    }

    Opened open(Actor actor, OpenSessionRequest request);

    FocusSessionResponse updateSignals(Actor actor, UUID sessionId, List<SignalType> unavailableSignals);

    FocusSessionResponse pause(Actor actor, UUID sessionId, Instant at);

    FocusSessionResponse resume(Actor actor, UUID sessionId, Instant at);

    /** Đóng lặp trả lại phiên đã đóng, không đổi closedAt. */
    FocusSessionResponse close(Actor actor, UUID sessionId, Instant at);
}
