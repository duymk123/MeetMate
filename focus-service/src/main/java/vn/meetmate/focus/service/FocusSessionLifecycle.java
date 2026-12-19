package vn.meetmate.focus.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.CloseReason;
import vn.meetmate.focus.common.PauseKind;
import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.entity.FocusSelfPause;
import vn.meetmate.focus.entity.FocusSession;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.repository.FocusSelfPauseRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Đổi trạng thái phiên giám sát, dùng chung cho API của desktop và các sự kiện họp. Mọi mốc được kéo về không sớm hơn
 * lần đổi trạng thái gần nhất, để đồng hồ máy chạy lệch hay sự kiện đến muộn không tạo khoảng âm hoặc chồng nhau.
 * Bên gọi đã khóa dòng meeting_focus_policies của cuộc họp.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class FocusSessionLifecycle {
    private final FocusSelfPauseRepository pauses;
    private final FocusWarningRepository warnings;

    public FocusSessionLifecycle(FocusSelfPauseRepository pauses, FocusWarningRepository warnings) {
        this.pauses = pauses;
        this.warnings = warnings;
    }

    /** ACTIVE sang SELF_PAUSED. Cảnh báo đang mở do desktop tự báo kết thúc (focus-engine.md). */
    public void pause(FocusSession session, Instant requestedAt) {
        Instant at = latest(requestedAt, session.getLastActivatedAt());
        addMonitored(session, at);
        pauses.save(newPause(session.getId(), PauseKind.SELF, at, null));
        session.setStatus(SessionStatus.SELF_PAUSED);
    }

    /** SELF_PAUSED sang ACTIVE. */
    public void resume(FocusSession session, Instant requestedAt) {
        session.setLastActivatedAt(endSelfPause(session, requestedAt));
        session.setStatus(SessionStatus.ACTIVE);
    }

    /** ACTIVE hoặc SELF_PAUSED sang CLOSED, đóng luôn khoảng tự tạm dừng và cảnh báo còn mở. */
    public void close(FocusSession session, Instant requestedAt, CloseReason reason) {
        Instant at;
        if (session.getStatus() == SessionStatus.SELF_PAUSED) {
            at = endSelfPause(session, requestedAt);
        } else {
            at = latest(requestedAt, session.getLastActivatedAt());
            addMonitored(session, at);
        }
        session.setStatus(SessionStatus.CLOSED);
        session.setClosedAt(at);
        session.setCloseReason(reason);
        for (FocusWarning warning : warnings.findOpenForUpdate(session.getId())) {
            warning.setEndedAt(latest(at, warning.getStartedAt()));
            warning.setAutoEnded(true);
        }
    }

    /** CLOSED sang ACTIVE khi vào lại phòng. Khoảng vắng mặt ghi riêng để không bị tính là đang được giám sát. */
    public void reopen(FocusSession session, Instant requestedAt) {
        Instant at = latest(requestedAt, session.getClosedAt());
        pauses.save(newPause(session.getId(), PauseKind.ABSENT, session.getClosedAt(), at));
        session.setStatus(SessionStatus.ACTIVE);
        session.setLastActivatedAt(at);
        session.setClosedAt(null);
        session.setCloseReason(null);
    }

    private Instant endSelfPause(FocusSession session, Instant requestedAt) {
        FocusSelfPause pause = pauses.findBySessionIdAndResumedAtIsNull(session.getId())
                .orElseThrow(() -> new IllegalStateException("Self-paused session without open pause"));
        Instant at = latest(requestedAt, pause.getPausedAt());
        pause.setResumedAt(at);
        session.setSelfPausedSeconds(session.getSelfPausedSeconds() + seconds(pause.getPausedAt(), at));
        return at;
    }

    private static void addMonitored(FocusSession session, Instant until) {
        session.setMonitoredSeconds(session.getMonitoredSeconds() + seconds(session.getLastActivatedAt(), until));
    }

    private static FocusSelfPause newPause(UUID sessionId, PauseKind kind, Instant from, Instant to) {
        FocusSelfPause pause = new FocusSelfPause();
        pause.setId(UUID.randomUUID());
        pause.setSessionId(sessionId);
        pause.setKind(kind);
        pause.setPausedAt(from);
        pause.setResumedAt(to);
        return pause;
    }

    private static int seconds(Instant from, Instant to) {
        return Math.toIntExact(Duration.between(from, to).toSeconds());
    }

    private static Instant latest(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
