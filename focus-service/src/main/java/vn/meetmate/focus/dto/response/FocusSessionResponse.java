package vn.meetmate.focus.dto.response;

import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.entity.FocusSession;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** FocusSession (focus-service-openapi.yaml). */
public record FocusSessionResponse(UUID sessionId, UUID meetingId, UUID userId, SessionStatus status,
                                   Instant openedAt, Instant closedAt, List<SignalType> unavailableSignals) {
    public static FocusSessionResponse from(FocusSession session) {
        return new FocusSessionResponse(session.getId(), session.getMeetingId(), session.getUserId(),
                session.getStatus(), session.getOpenedAt(), session.getClosedAt(), session.getUnavailableSignals());
    }
}
