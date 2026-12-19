package vn.meetmate.focus.service.impl;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.WarningStatus;
import vn.meetmate.focus.dto.response.MyFocusMeeting;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;
import vn.meetmate.focus.dto.response.ParticipantReportResponse;
import vn.meetmate.focus.dto.response.WarningResponse;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.entity.WarningDispute;
import vn.meetmate.focus.exception.BusinessException;
import vn.meetmate.focus.repository.AppCatalogQueries;
import vn.meetmate.focus.repository.FocusParticipantReportRepository;
import vn.meetmate.focus.repository.FocusReportRepository;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.repository.WarningDisputeRepository;
import vn.meetmate.focus.service.MyFocusService;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MyFocusServiceImpl implements MyFocusService {
    private final FocusSessionRepository sessions;
    private final MeetingFocusPolicyRepository policies;
    private final FocusWarningRepository warnings;
    private final WarningDisputeRepository disputes;
    private final FocusReportRepository reports;
    private final FocusParticipantReportRepository participantReports;
    private final AppCatalogQueries catalog;

    public MyFocusServiceImpl(FocusSessionRepository sessions, MeetingFocusPolicyRepository policies,
                              FocusWarningRepository warnings, WarningDisputeRepository disputes,
                              FocusReportRepository reports, FocusParticipantReportRepository participantReports,
                              AppCatalogQueries catalog) {
        this.sessions = sessions;
        this.policies = policies;
        this.warnings = warnings;
        this.disputes = disputes;
        this.reports = reports;
        this.participantReports = participantReports;
        this.catalog = catalog;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MyFocusMeeting> meetings(Actor actor, int page, int size) {
        return sessions.findMyMeetings(actor.userId(), PageRequest.of(page, size));
    }

    @Override
    @Transactional(readOnly = true)
    public ParticipantFocusDetail detail(Actor actor, UUID meetingId) {
        UUID userId = actor.userId();
        FocusReport report = reports.findById(meetingId).orElse(null);
        if (report != null && report.getPurgedAt() != null) {
            // Phiên đã bị xóa nên không còn biết người gọi có trong cuộc họp hay không. 410 không kèm dữ liệu nào.
            throw new BusinessException(ErrorCode.FOCUS_REPORT_EXPIRED, "Focus data has been deleted");
        }
        if (!sessions.existsByMeetingIdAndUserId(meetingId, userId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
        }
        MeetingFocusPolicy policy = policies.findById(meetingId)
                .orElseThrow(() -> new IllegalStateException("Focus session without policy"));
        List<FocusWarning> mine = warnings.findByMeetingIdAndUserIdOrderByStartedAtAscIdAsc(meetingId, userId);
        long pending = mine.stream().filter(warning -> warning.getStatus() == WarningStatus.DISPUTED).count();
        ParticipantReportResponse myReport = report == null ? null
                : participantReports.findByMeetingIdAndUserId(meetingId, userId)
                        .map(row -> ParticipantReportResponse.from(row, pending)).orElse(null);
        return new ParticipantFocusDetail(meetingId, policy.getMeetingTitle(), userId, myReport,
                report == null ? null : report.getDisputeDeadline(), toResponses(mine));
    }

    private List<WarningResponse> toResponses(List<FocusWarning> items) {
        Map<UUID, WarningDispute> byWarning = disputes.findAllById(items.stream().map(FocusWarning::getId).toList())
                .stream().collect(Collectors.toMap(WarningDispute::getWarningId, Function.identity()));
        Map<String, String> names = catalog.displayNames(items.stream().map(FocusWarning::getCatalogItemKey)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return items.stream()
                .map(warning -> WarningResponse.from(warning, byWarning.get(warning.getId()),
                        warning.getCatalogItemKey() == null ? null : names.get(warning.getCatalogItemKey())))
                .toList();
    }
}
