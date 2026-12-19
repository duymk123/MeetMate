package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.focus.client.MeetingClient;
import vn.meetmate.focus.client.MeetingClient.Participant;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.CloseReason;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.MeetingStatus;
import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.dto.request.OpenSessionRequest;
import vn.meetmate.focus.dto.response.FocusSessionBundle;
import vn.meetmate.focus.dto.response.FocusSessionResponse;
import vn.meetmate.focus.dto.response.LockedPolicy;
import vn.meetmate.focus.entity.FocusSession;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.AppCatalogQueries;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.service.FocusLiveStatus;
import vn.meetmate.focus.service.FocusSessionLifecycle;
import vn.meetmate.focus.service.FocusSessionService;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Mỗi thao tác khóa dòng meeting_focus_policies rồi mới đọc phiên, nên mở song song không tạo hai phiên và số liệu
 * trực tiếp không bị tính chồng. READ_COMMITTED để sau khi chờ khóa đọc thấy dữ liệu transaction trước vừa ghi.
 */
@Service
public class FocusSessionServiceImpl implements FocusSessionService {
    private final MeetingClient meetings;
    private final MeetingFocusPolicyRepository policies;
    private final FocusSessionRepository sessions;
    private final FocusSessionLifecycle lifecycle;
    private final FocusLiveStatus liveStatus;
    private final AppCatalogQueries catalog;
    private final Clock clock;
    private final TransactionTemplate tx;

    public FocusSessionServiceImpl(MeetingClient meetings, MeetingFocusPolicyRepository policies,
                                   FocusSessionRepository sessions, FocusSessionLifecycle lifecycle,
                                   FocusLiveStatus liveStatus, AppCatalogQueries catalog, Clock clock,
                                   PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.policies = policies;
        this.sessions = sessions;
        this.lifecycle = lifecycle;
        this.liveStatus = liveStatus;
        this.catalog = catalog;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public Opened open(Actor actor, OpenSessionRequest request) {
        // Lấy giờ trước khi hỏi: người này còn JOINED ở mốc này, nên participant.left có occurredAt sớm hơn là của lần
        // vào trước, còn muộn hơn là rời phòng thật và phải đóng phiên.
        Instant askedAt = now();
        Participant participant = meetings.getParticipant(request.meetingId(), actor.userId());
        requireMonitorable(participant);
        return tx.execute(status -> open(actor, request, participant, askedAt));
    }

    private Opened open(Actor actor, OpenSessionRequest request, Participant participant, Instant askedAt) {
        // Chưa có dòng khi meeting.started chưa tới: desktop thử lại sau vài giây.
        MeetingFocusPolicy policy = policies.findByIdForUpdate(request.meetingId())
                .orElseThrow(() -> invalidState("Focus policy is not ready"));
        if (policy.getMeetingStatus() == MeetingStatus.ENDED) {
            throw invalidState("Meeting has ended");
        }
        if (!policy.isEnabled()) {
            throw new BusinessException(ErrorCode.FOCUS_NOT_ENABLED, "Focus monitoring is off for this meeting");
        }
        Optional<FocusSession> existing = sessions.findByMeetingIdAndUserId(request.meetingId(), actor.userId());
        FocusLiveStatus.Counts before = liveStatus.counts(request.meetingId());
        FocusSession session = existing.orElseGet(() -> newSession(actor, request.meetingId(), askedAt));
        if (session.getStatus() == SessionStatus.CLOSED) {
            lifecycle.reopen(session, askedAt);
        }
        session.setDisplayName(participant.displayName());
        session.setUnavailableSignals(distinct(request.unavailableSignals()));
        session.setAppVersion(request.appVersion());
        sessions.save(session);
        liveStatus.publishIfChanged(policy, before, now());

        int catalogVersion = catalog.catalogVersion()
                .orElseThrow(() -> new IllegalStateException("focus_settings has no global row"));
        return new Opened(existing.isEmpty(), new FocusSessionBundle(FocusSessionResponse.from(session),
                LockedPolicy.from(policy), catalogVersion));
    }

    @Override
    public FocusSessionResponse updateSignals(Actor actor, UUID sessionId, List<SignalType> unavailableSignals) {
        return change(actor, sessionId, (session, now) -> session.setUnavailableSignals(distinct(unavailableSignals)));
    }

    @Override
    public FocusSessionResponse pause(Actor actor, UUID sessionId, Instant at) {
        return change(actor, sessionId, (session, now) -> {
            requireStatus(session, SessionStatus.ACTIVE);
            lifecycle.pause(session, notAfter(at, now));
        });
    }

    @Override
    public FocusSessionResponse resume(Actor actor, UUID sessionId, Instant at) {
        return change(actor, sessionId, (session, now) -> {
            requireStatus(session, SessionStatus.SELF_PAUSED);
            lifecycle.resume(session, notAfter(at, now));
        });
    }

    @Override
    public FocusSessionResponse close(Actor actor, UUID sessionId, Instant at) {
        return change(actor, sessionId, (session, now) -> {
            if (session.getStatus() != SessionStatus.CLOSED) {
                lifecycle.close(session, notAfter(at, now), CloseReason.CLIENT_CLOSED);
            }
        });
    }

    /** Khóa cuộc họp, nạp phiên của người gọi, đổi phiên rồi phát số liệu trực tiếp nếu đổi. */
    private FocusSessionResponse change(Actor actor, UUID sessionId, BiConsumer<FocusSession, Instant> action) {
        return tx.execute(status -> {
            UUID meetingId = sessions.findMeetingIdOfOwn(sessionId, actor.userId())
                    .orElseThrow(FocusSessionServiceImpl::notFound);
            MeetingFocusPolicy policy = policies.findByIdForUpdate(meetingId)
                    .orElseThrow(() -> new IllegalStateException("Focus session without policy"));
            FocusSession session = sessions.findById(sessionId).orElseThrow(FocusSessionServiceImpl::notFound);
            FocusLiveStatus.Counts before = liveStatus.counts(meetingId);
            Instant now = now();
            action.accept(session, now);
            liveStatus.publishIfChanged(policy, before, now);
            return FocusSessionResponse.from(session);
        });
    }

    /** UC-FOCUS-02 bước 2. Người bị bỏ khỏi cuộc họp nhận 404 như người ngoài. */
    private static void requireMonitorable(Participant participant) {
        if ("REMOVED".equals(participant.status())) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
        }
        if (!"LIVE".equals(participant.meetingStatus())) {
            throw invalidState("Meeting is not LIVE");
        }
        if (!"JOINED".equals(participant.status())) {
            throw invalidState("You have not joined the meeting");
        }
        if (!participant.consentValid()) {
            throw new BusinessException(ErrorCode.CONSENT_REQUIRED, "Consent to the current terms is required");
        }
    }

    private static void requireStatus(FocusSession session, SessionStatus expected) {
        if (session.getStatus() != expected) {
            throw invalidState("Session is not " + expected);
        }
    }

    private static FocusSession newSession(Actor actor, UUID meetingId, Instant openedAt) {
        FocusSession session = new FocusSession();
        session.setId(UUID.randomUUID());
        session.setMeetingId(meetingId);
        session.setUserId(actor.userId());
        session.setOpenedAt(openedAt);
        session.setLastActivatedAt(openedAt);
        return session;
    }

    private static List<SignalType> distinct(List<SignalType> signals) {
        return signals.stream().distinct().sorted().toList();
    }

    private static Instant notAfter(Instant at, Instant now) {
        return at.isAfter(now) ? now : at.truncatedTo(ChronoUnit.MICROS);
    }

    /** Cột DATETIME(6) chỉ giữ tới micro giây: cắt trước để response khớp với dữ liệu đã lưu. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Session not found");
    }

    private static BusinessException invalidState(String message) {
        return new BusinessException(ErrorCode.INVALID_STATE, message);
    }
}
