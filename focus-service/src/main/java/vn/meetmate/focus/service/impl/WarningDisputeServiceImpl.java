package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.DisputeDecision;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.WarningStatus;
import vn.meetmate.focus.dto.request.DisputeWarningRequest;
import vn.meetmate.focus.dto.request.ResolveDisputeRequest;
import vn.meetmate.focus.dto.response.WarningResponse;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.FocusSession;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.entity.WarningDispute;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.messaging.OutboxWriter;
import vn.meetmate.focus.repository.FocusReportRepository;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.repository.WarningDisputeRepository;
import vn.meetmate.focus.service.FocusReportBuilder;
import vn.meetmate.focus.service.FocusViews;
import vn.meetmate.focus.service.WarningDisputeService;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Mỗi thao tác khóa dòng cảnh báo trước khi kiểm trạng thái, nên hai request song song chỉ một bên đổi được. */
@Service
public class WarningDisputeServiceImpl implements WarningDisputeService {
    private final FocusWarningRepository warnings;
    private final WarningDisputeRepository disputes;
    private final FocusSessionRepository sessions;
    private final MeetingFocusPolicyRepository policies;
    private final FocusReportRepository reports;
    private final FocusReportBuilder builder;
    private final FocusViews views;
    private final OutboxWriter outbox;
    private final Clock clock;

    public WarningDisputeServiceImpl(FocusWarningRepository warnings, WarningDisputeRepository disputes,
                                     FocusSessionRepository sessions, MeetingFocusPolicyRepository policies,
                                     FocusReportRepository reports, FocusReportBuilder builder, FocusViews views,
                                     OutboxWriter outbox, Clock clock) {
        this.warnings = warnings;
        this.disputes = disputes;
        this.sessions = sessions;
        this.policies = policies;
        this.reports = reports;
        this.builder = builder;
        this.views = views;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Override
    @Transactional
    public WarningResponse acknowledge(Actor actor, UUID warningId) {
        FocusWarning warning = lockOwn(actor, warningId);
        if (warning.getStatus() != WarningStatus.RAISED) {
            throw invalidState("Warning is not RAISED");
        }
        warning.setStatus(WarningStatus.ACKNOWLEDGED);
        warning.setAcknowledgedAt(now());
        return views.warning(warning);
    }

    @Override
    @Transactional
    public WarningResponse dispute(Actor actor, UUID warningId, DisputeWarningRequest request) {
        FocusWarning warning = lockOwn(actor, warningId);
        if (warning.getStatus() != WarningStatus.RAISED && warning.getStatus() != WarningStatus.ACKNOWLEDGED) {
            throw new BusinessException(ErrorCode.DISPUTE_ALREADY_EXISTS, "Warning already has a dispute");
        }
        // Hạn giải trình tính từ khi có báo cáo (BR-FOCUS-05), nên trước đó chưa giải trình được.
        FocusReport report = reports.findById(warning.getMeetingId())
                .orElseThrow(() -> invalidState("Focus report is not ready"));
        Instant now = now();
        if (!now.isBefore(report.getDisputeDeadline())) {
            throw new BusinessException(ErrorCode.DISPUTE_WINDOW_CLOSED, "Dispute window is closed");
        }

        WarningDispute dispute = new WarningDispute();
        dispute.setWarningId(warning.getId());
        dispute.setMeetingId(warning.getMeetingId());
        dispute.setUserId(actor.userId());
        dispute.setReason(request.reason());
        dispute.setSubmittedAt(now);
        disputes.save(dispute);
        warning.setStatus(WarningStatus.DISPUTED);

        MeetingFocusPolicy policy = policy(warning.getMeetingId());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("warningId", warning.getId());
        fields.put("meetingId", warning.getMeetingId());
        fields.put("hostId", policy.getHostId());
        fields.put("userId", actor.userId());
        fields.put("displayName", session(warning).getDisplayName());
        fields.put("meetingTitle", policy.getMeetingTitle());
        fields.put("reviewDeadline", report.getReviewDeadline());
        outbox.append(KafkaTopics.FOCUS_WARNING_DISPUTED, warning.getId(), now, fields);
        return views.warning(warning);
    }

    /**
     * READ_COMMITTED: chủ trì bỏ hai cảnh báo của cùng một người song song thì lần chờ khóa báo cáo sau phải thấy
     * cảnh báo lần trước vừa bỏ. REPEATABLE_READ mặc định của MySQL đọc lại ảnh chụp cũ và tính sai.
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WarningResponse resolve(Actor actor, UUID warningId, ResolveDisputeRequest request) {
        FocusWarning warning = warnings.findByIdForUpdate(warningId).orElseThrow(WarningDisputeServiceImpl::notFound);
        MeetingFocusPolicy policy = policy(warning.getMeetingId());
        if (!policy.getHostId().equals(actor.userId())) {
            // Người ngoài cuộc họp không được biết cảnh báo có tồn tại (docs/api/README.md).
            throw sessions.existsByMeetingIdAndUserId(warning.getMeetingId(), actor.userId())
                    ? new BusinessException(ErrorCode.FORBIDDEN, "Only the host can resolve disputes") : notFound();
        }
        if (warning.getStatus() != WarningStatus.DISPUTED) {
            throw invalidState("Warning is not DISPUTED");
        }
        FocusReport report = reports.findById(warning.getMeetingId())
                .orElseThrow(() -> new IllegalStateException("Disputed warning without report"));
        Instant now = now();
        if (!now.isBefore(report.getReviewDeadline())) {
            throw new BusinessException(ErrorCode.DISPUTE_REVIEW_CLOSED, "Review window is closed");
        }

        WarningDispute dispute = disputes.findById(warningId)
                .orElseThrow(() -> new IllegalStateException("Disputed warning without dispute"));
        dispute.setDecision(request.decision());
        dispute.setResponse(request.response());
        dispute.setResolvedBy(actor.userId());
        dispute.setResolvedAt(now);
        warning.setStatus(request.decision().warningStatus());
        if (request.decision() == DisputeDecision.DISMISS) {
            builder.recalculate(policy, warning.getUserId());
        }

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("warningId", warning.getId());
        fields.put("meetingId", warning.getMeetingId());
        fields.put("userId", warning.getUserId());
        fields.put("meetingTitle", policy.getMeetingTitle());
        fields.put("decision", warning.getStatus());
        fields.put("resolvedBy", actor.userId());
        outbox.append(KafkaTopics.FOCUS_DISPUTE_RESOLVED, warning.getId(), now, fields);
        return views.warning(warning);
    }

    /** Cảnh báo của người khác trả 404 như không tồn tại (UC-FOCUS-07 E3). */
    private FocusWarning lockOwn(Actor actor, UUID warningId) {
        return warnings.findByIdForUpdate(warningId)
                .filter(warning -> warning.getUserId().equals(actor.userId()))
                .orElseThrow(WarningDisputeServiceImpl::notFound);
    }

    private MeetingFocusPolicy policy(UUID meetingId) {
        return policies.findById(meetingId)
                .orElseThrow(() -> new IllegalStateException("Focus warning without policy"));
    }

    private FocusSession session(FocusWarning warning) {
        return sessions.findById(warning.getSessionId())
                .orElseThrow(() -> new IllegalStateException("Focus warning without session"));
    }

    /** Cột DATETIME(6) chỉ giữ tới micro giây: cắt trước để response khớp với dữ liệu đã lưu. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Warning not found");
    }

    private static BusinessException invalidState(String message) {
        return new BusinessException(ErrorCode.INVALID_STATE, message);
    }
}
