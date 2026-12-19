package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.dto.response.LiveStatusResponse;
import vn.meetmate.focus.dto.response.MeetingFocusReport;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;
import vn.meetmate.focus.dto.response.ParticipantReportResponse;
import vn.meetmate.focus.entity.FocusParticipantReport;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.FocusParticipantReportRepository;
import vn.meetmate.focus.repository.FocusReportRepository;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.service.FocusLiveStatus;
import vn.meetmate.focus.service.FocusReportService;
import vn.meetmate.focus.service.FocusViews;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class FocusReportServiceImpl implements FocusReportService {
    private final MeetingFocusPolicyRepository policies;
    private final FocusSessionRepository sessions;
    private final FocusWarningRepository warnings;
    private final FocusReportRepository reports;
    private final FocusParticipantReportRepository participantReports;
    private final FocusLiveStatus liveStatus;
    private final FocusViews views;
    private final Clock clock;

    public FocusReportServiceImpl(MeetingFocusPolicyRepository policies, FocusSessionRepository sessions,
                                  FocusWarningRepository warnings, FocusReportRepository reports,
                                  FocusParticipantReportRepository participantReports, FocusLiveStatus liveStatus,
                                  FocusViews views, Clock clock) {
        this.policies = policies;
        this.sessions = sessions;
        this.warnings = warnings;
        this.reports = reports;
        this.participantReports = participantReports;
        this.liveStatus = liveStatus;
        this.views = views;
        this.clock = clock;
    }

    @Override
    public LiveStatusResponse liveStatus(Actor actor, UUID meetingId) {
        requireHost(actor, meetingId);
        FocusLiveStatus.Counts counts = liveStatus.counts(meetingId);
        return new LiveStatusResponse(meetingId, counts.distracted(), counts.monitored(), clock.instant());
    }

    @Override
    public MeetingFocusReport report(Actor actor, UUID meetingId) {
        requireHost(actor, meetingId);
        FocusReport report = readyReport(meetingId);
        if (report.getPurgedAt() != null) {
            throw new BusinessException(ErrorCode.FOCUS_REPORT_EXPIRED, "Focus data has been deleted",
                    Map.of("anonymousSummary", report.getAnonymousSummary()));
        }
        List<FocusWarning> all = warnings.findByMeetingIdOrderByStartedAtAscIdAsc(meetingId);
        Map<UUID, List<FocusWarning>> byUser = all.stream().collect(Collectors.groupingBy(FocusWarning::getUserId));
        List<ParticipantReportResponse> people = participantReports.findByMeetingId(meetingId).stream()
                .sorted(Comparator.comparing(FocusParticipantReport::getDisplayName)
                        .thenComparing(FocusParticipantReport::getUserId))
                .map(person -> ParticipantReportResponse.from(person, FocusViews.pendingDisputes(
                        byUser.getOrDefault(person.getUserId(), List.of()))))
                .toList();
        return new MeetingFocusReport(meetingId, report.getGeneratedAt(), report.getDisputeDeadline(),
                report.getReviewDeadline(), people, views.warnings(all));
    }

    @Override
    public ParticipantFocusDetail participant(Actor actor, UUID meetingId, UUID userId) {
        MeetingFocusPolicy policy = requireHost(actor, meetingId);
        // Trong lúc họp chủ trì không được biết ai bị cảnh báo (C06), nên chưa có báo cáo thì chưa trả gì.
        FocusReport report = readyReport(meetingId);
        if (report.getPurgedAt() != null) {
            throw new BusinessException(ErrorCode.FOCUS_REPORT_EXPIRED, "Focus data has been deleted");
        }
        if (!sessions.existsByMeetingIdAndUserId(meetingId, userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Participant not found");
        }
        return views.detail(policy, report, userId);
    }

    private MeetingFocusPolicy requireHost(Actor actor, UUID meetingId) {
        MeetingFocusPolicy policy = policies.findById(meetingId).filter(MeetingFocusPolicy::isEnabled)
                .orElseThrow(FocusReportServiceImpl::meetingNotFound);
        if (!policy.getHostId().equals(actor.userId())) {
            throw sessions.existsByMeetingIdAndUserId(meetingId, actor.userId())
                    ? new BusinessException(ErrorCode.FORBIDDEN, "Only the host can view this") : meetingNotFound();
        }
        return policy;
    }

    private FocusReport readyReport(UUID meetingId) {
        return reports.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.REPORT_NOT_READY, "Focus report is not ready"));
    }

    private static BusinessException meetingNotFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
    }
}
