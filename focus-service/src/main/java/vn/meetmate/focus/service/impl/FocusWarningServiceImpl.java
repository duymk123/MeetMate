package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.AppCategory;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.MeetingStatus;
import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.dto.request.RaiseWarningRequest;
import vn.meetmate.focus.dto.response.WarningResponse;
import vn.meetmate.focus.entity.FocusSession;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.service.FocusLiveStatus;
import vn.meetmate.focus.service.FocusReportBuilder;
import vn.meetmate.focus.service.FocusViews;
import vn.meetmate.focus.service.FocusWarningService;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * Khóa dòng meeting_focus_policies rồi mới đọc phiên và cảnh báo, như FocusSessionServiceImpl. Cảnh báo tới trước hay
 * sau meeting.ended đều rõ ràng: trước thì nằm trong báo cáo, sau thì báo cáo của người đó được tính lại.
 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class FocusWarningServiceImpl implements FocusWarningService {
    /** Máy mất mạng lúc cuối buổi còn bấy nhiêu thời gian để gửi nốt (UC-FOCUS-04 A3). */
    private static final Duration LATE_WINDOW = Duration.ofMinutes(5);

    private final MeetingFocusPolicyRepository policies;
    private final FocusSessionRepository sessions;
    private final FocusWarningRepository warnings;
    private final FocusLiveStatus liveStatus;
    private final FocusReportBuilder reports;
    private final FocusViews views;
    private final Clock clock;

    public FocusWarningServiceImpl(MeetingFocusPolicyRepository policies, FocusSessionRepository sessions,
                                   FocusWarningRepository warnings, FocusLiveStatus liveStatus,
                                   FocusReportBuilder reports, FocusViews views, Clock clock) {
        this.policies = policies;
        this.sessions = sessions;
        this.warnings = warnings;
        this.liveStatus = liveStatus;
        this.reports = reports;
        this.views = views;
        this.clock = clock;
    }

    @Override
    public Raised raise(Actor actor, UUID sessionId, RaiseWarningRequest request) {
        requireOrdered(request.startedAt(), request.endedAt());
        UUID meetingId = sessions.findMeetingIdOfOwn(sessionId, actor.userId())
                .orElseThrow(() -> notFound("Session not found"));
        Context context = new Context(lockPolicy(meetingId), session(sessionId), now());

        Optional<FocusWarning> existing = warnings.findByClientEventForUpdate(sessionId, request.clientEventId());
        if (existing.isPresent()) {
            // Phản hồi lần trước bị mất rồi tín hiệu hết: desktop gửi lại kèm endedAt thay cho PATCH.
            if (request.endedAt() != null) {
                tryEnd(context, existing.get(), context.notAfterEnd(request.endedAt()));
            }
            return new Raised(false, views.warning(existing.get()));
        }

        requireAccepted(context, request);
        FocusLiveStatus.Counts before = liveStatus.counts(meetingId);
        FocusWarning warning = warnings.save(newWarning(context, request));
        afterChange(context, warning, before);
        return new Raised(true, views.warning(warning));
    }

    @Override
    public WarningResponse end(Actor actor, UUID warningId, Instant endedAt) {
        UUID meetingId = warnings.findMeetingIdOfOwn(warningId, actor.userId())
                .orElseThrow(() -> notFound("Warning not found"));
        MeetingFocusPolicy policy = lockPolicy(meetingId);
        FocusWarning warning = warnings.findByIdForUpdate(warningId).orElseThrow(() -> notFound("Warning not found"));
        Context context = new Context(policy, session(warning.getSessionId()), now());
        requireOrdered(warning.getStartedAt(), endedAt);

        Instant end = context.notAfterEnd(endedAt);
        if (!end.equals(warning.getEndedAt()) && !tryEnd(context, warning, end)) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "Warning already has another endedAt");
        }
        return views.warning(warning);
    }

    /** false khi cảnh báo đã có mốc kết thúc không được đổi. */
    private boolean tryEnd(Context context, FocusWarning warning, Instant requested) {
        Instant end = latest(requested, warning.getStartedAt());
        boolean correctable = warning.isAutoEnded() && end.isBefore(warning.getEndedAt()) && !context.tooLate();
        if (warning.getEndedAt() != null && !correctable) {
            return false;
        }
        FocusLiveStatus.Counts before = liveStatus.counts(context.policy().getMeetingId());
        warning.setEndedAt(end);
        warning.setAutoEnded(false);
        afterChange(context, warning, before);
        return true;
    }

    private void afterChange(Context context, FocusWarning warning, FocusLiveStatus.Counts before) {
        liveStatus.publishIfChanged(context.policy(), before, context.now());
        if (context.ended()) {
            reports.recalculate(context.policy(), warning.getUserId());
        }
    }

    private static void requireAccepted(Context context, RaiseWarningRequest request) {
        MeetingFocusPolicy policy = context.policy();
        // E1. Phiên đã đóng chỉ còn nhận cảnh báo trong thời gian gửi muộn sau khi cuộc họp kết thúc (A3).
        if (context.session().getStatus() == SessionStatus.CLOSED && (!context.ended() || context.tooLate())) {
            throw notFound("Session is closed");
        }
        if (!policy.getEnabledSignals().contains(request.signal())) {
            throw new BusinessException(ErrorCode.SIGNAL_NOT_ENABLED, "Signal is not enabled for this meeting");
        }
        if (request.signal() != SignalType.S1_OFF_MEETING_APP
                && (request.appCategory() != null || request.catalogItemKey() != null)) {
            throw invalid("appCategory and catalogItemKey are only allowed with S1_OFF_MEETING_APP");
        }
        if (request.appCategory() == AppCategory.MEETING
                || request.catalogItemKey() != null && policy.getAppExceptions().contains(request.catalogItemKey())) {
            throw invalid("This app never raises a warning");
        }
        // E3. Trong lúc họp chưa biết các khoảng PAUSED (chỉ có trong meeting.ended): báo cáo tự cắt phần đó.
        Instant startedAt = request.startedAt();
        if (startedAt.isBefore(policy.getMeetingStartedAt()) || !startedAt.isBefore(context.latestAllowed())
                || FocusReportBuilder.meetingPauses(policy).stream().anyMatch(pause -> pause.contains(startedAt))) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "startedAt is outside the LIVE period");
        }
    }

    private static FocusWarning newWarning(Context context, RaiseWarningRequest request) {
        FocusSession session = context.session();
        FocusWarning warning = new FocusWarning();
        warning.setId(UUID.randomUUID());
        warning.setSessionId(session.getId());
        warning.setMeetingId(session.getMeetingId());
        warning.setUserId(session.getUserId());
        warning.setClientEventId(request.clientEventId());
        warning.setSignalType(request.signal());
        warning.setAppCategory(request.appCategory());
        warning.setCatalogItemKey(request.catalogItemKey());
        warning.setStartedAt(request.startedAt().truncatedTo(ChronoUnit.MICROS));
        warning.setOffsetMs(Duration.between(context.policy().getMeetingStartedAt(), warning.getStartedAt()).toMillis());
        warning.setConfidence(request.confidence().setScale(3, RoundingMode.HALF_UP));
        if (request.endedAt() != null) {
            warning.setEndedAt(latest(context.notAfterEnd(request.endedAt()), warning.getStartedAt()));
        } else if (session.getStatus() == SessionStatus.CLOSED) {
            // Phiên đã đóng thì không còn gì đóng cảnh báo này nữa.
            warning.setEndedAt(latest(session.getClosedAt(), warning.getStartedAt()));
            warning.setAutoEnded(true);
        }
        return warning;
    }

    private MeetingFocusPolicy lockPolicy(UUID meetingId) {
        return policies.findByIdForUpdate(meetingId)
                .orElseThrow(() -> new IllegalStateException("Focus session without policy"));
    }

    private FocusSession session(UUID sessionId) {
        // Job xóa dữ liệu có thể vừa xóa phiên trong lúc chờ khóa.
        return sessions.findById(sessionId).orElseThrow(() -> notFound("Session not found"));
    }

    /** Cuộc họp và phiên đã khóa, cùng giờ server của request. */
    private record Context(MeetingFocusPolicy policy, FocusSession session, Instant now) {

        boolean ended() {
            return policy.getMeetingStatus() == MeetingStatus.ENDED;
        }

        boolean tooLate() {
            return ended() && now.isAfter(policy.getMeetingEndedAt().plus(LATE_WINDOW));
        }

        /** Mốc muộn nhất một tín hiệu có thể còn chạy: giờ server, lúc phiên đóng hoặc lúc cuộc họp kết thúc. */
        Instant latestAllowed() {
            Instant limit = session.getClosedAt() != null ? earliest(now, session.getClosedAt()) : now;
            return ended() ? earliest(limit, policy.getMeetingEndedAt()) : limit;
        }

        /** Đồng hồ máy nhanh hơn thì kéo mốc về latestAllowed, không báo lỗi. */
        Instant notAfterEnd(Instant at) {
            return earliest(at.truncatedTo(ChronoUnit.MICROS), latestAllowed());
        }
    }

    private static void requireOrdered(Instant startedAt, Instant endedAt) {
        if (endedAt != null && endedAt.isBefore(startedAt)) {
            throw invalid("endedAt must not be before startedAt");
        }
    }

    /** Cột DATETIME(6) chỉ giữ tới micro giây: cắt trước để response khớp với dữ liệu đã lưu. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Instant earliest(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private static Instant latest(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    private static BusinessException notFound(String message) {
        return new BusinessException(ErrorCode.NOT_FOUND, message);
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }
}
