package vn.meetmate.focus.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.PauseKind;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.common.WarningStatus;
import vn.meetmate.focus.entity.AnonymousSummary;
import vn.meetmate.focus.entity.FocusParticipantReport;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.FocusSelfPause;
import vn.meetmate.focus.entity.FocusSession;
import vn.meetmate.focus.entity.FocusSettings;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.messaging.OutboxWriter;
import vn.meetmate.focus.repository.FocusParticipantReportRepository;
import vn.meetmate.focus.repository.FocusReportRepository;
import vn.meetmate.focus.repository.FocusSelfPauseRepository;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusSettingsRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.service.FocusReportCalculator.Distraction;
import vn.meetmate.focus.service.FocusReportCalculator.Interval;
import vn.meetmate.focus.service.FocusReportCalculator.WarningSpan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tạo và tính lại báo cáo tập trung từ phiên, khoảng tạm dừng và cảnh báo (UC-FOCUS-05). Công thức nằm ở
 * FocusReportCalculator. Chỉ gọi khi cuộc họp đã ENDED: lúc đó mới biết các khoảng cuộc họp PAUSED, và mọi cảnh báo
 * đều đã có endedAt. Transaction của bên gọi phải là READ_COMMITTED để thấy dữ liệu vừa ghi sau khi chờ khóa.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class FocusReportBuilder {
    /** Cảnh báo chủ trì đã bỏ không vào báo cáo. */
    private static final Set<WarningStatus> DISMISSED = EnumSet.of(WarningStatus.DISMISSED);
    /** Số liệu giữ lại sau khi xóa bỏ thêm giải trình chủ trì chưa xử lý (UC-FOCUS-08 A1). */
    private static final Set<WarningStatus> DISMISSED_OR_PENDING =
            EnumSet.of(WarningStatus.DISMISSED, WarningStatus.DISPUTED);

    private final FocusSessionRepository sessions;
    private final FocusSelfPauseRepository selfPauses;
    private final FocusWarningRepository warnings;
    private final FocusReportRepository reports;
    private final FocusParticipantReportRepository participantReports;
    private final FocusSettingsRepository settings;
    private final OutboxWriter outbox;

    public FocusReportBuilder(FocusSessionRepository sessions, FocusSelfPauseRepository selfPauses,
                              FocusWarningRepository warnings, FocusReportRepository reports,
                              FocusParticipantReportRepository participantReports, FocusSettingsRepository settings,
                              OutboxWriter outbox) {
        this.sessions = sessions;
        this.selfPauses = selfPauses;
        this.warnings = warnings;
        this.reports = reports;
        this.participantReports = participantReports;
        this.settings = settings;
        this.outbox = outbox;
    }

    /** Tạo báo cáo ngay khi cuộc họp kết thúc, tính hai hạn và phát focus.report-ready. */
    public void create(MeetingFocusPolicy policy, Instant now) {
        UUID meetingId = policy.getMeetingId();
        FocusSettings config = settings.findById(FocusSettings.GLOBAL)
                .orElseThrow(() -> new IllegalStateException("focus_settings has no global row"));
        FocusReport report = new FocusReport();
        report.setMeetingId(meetingId);
        report.setGeneratedAt(now);
        report.setDisputeDeadline(now.plus(Duration.ofDays(config.getDisputeWindowDays())));
        report.setReviewDeadline(report.getDisputeDeadline().plus(Duration.ofDays(config.getReviewWindowDays())));
        reports.save(report);

        Map<UUID, List<FocusWarning>> counted = counted(
                warnings.findByMeetingIdOrderByStartedAtAscIdAsc(meetingId).stream(), DISMISSED)
                .collect(Collectors.groupingBy(FocusWarning::getUserId, LinkedHashMap::new, Collectors.toList()));
        for (FocusSession session : sessions.findByMeetingId(meetingId)) {
            List<FocusSelfPause> pauses = selfPauses.findBySessionId(session.getId());
            List<Interval> monitored = monitored(policy, session, pauses);
            int monitoredSeconds = FocusReportCalculator.seconds(monitored);
            // Mở phiên rồi tạm dừng ngay tới hết họp: không có gì để báo cáo, và không chia được cho 0.
            if (monitoredSeconds > 0) {
                participantReports.save(participantReport(session, monitoredSeconds,
                        selfPausedSeconds(policy, pauses),
                        distraction(monitored, monitoredSeconds, counted.getOrDefault(session.getUserId(), List.of()))));
            }
        }

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meetingId);
        fields.put("teamId", policy.getTeamId());
        fields.put("hostId", policy.getHostId());
        fields.put("meetingTitle", policy.getMeetingTitle());
        fields.put("disputeDeadline", report.getDisputeDeadline());
        fields.put("reviewDeadline", report.getReviewDeadline());
        fields.put("participantsWithWarnings", counted.entrySet().stream()
                .map(entry -> Map.of("userId", entry.getKey(), "warningCount", entry.getValue().size())).toList());
        outbox.append(KafkaTopics.FOCUS_REPORT_READY, meetingId, now, fields);
    }

    /**
     * Tính lại phần phụ thuộc vào cảnh báo của một người: chủ trì bỏ cảnh báo, cảnh báo gửi muộn, hoặc mốc kết thúc
     * được báo lại. Thời gian được giám sát không đổi nên giữ giá trị đã có.
     */
    public void recalculate(MeetingFocusPolicy policy, UUID userId) {
        UUID meetingId = policy.getMeetingId();
        participantReports.findForUpdate(meetingId, userId).ifPresent(report -> {
            List<FocusWarning> counted = counted(warnings
                    .findByMeetingIdAndUserIdOrderByStartedAtAscIdAsc(meetingId, userId).stream(), DISMISSED).toList();
            Distraction distraction = distraction(monitored(policy, userId), report.getMonitoredSeconds(), counted);
            report.setWarningCounts(distraction.warningCounts());
            report.setDistractedSeconds(distraction.distractedSeconds());
            report.setFocusRatio(distraction.focusRatio());
        });
    }

    /** Số liệu không tên giữ lại khi xóa dữ liệu từng người (BR-FOCUS-05). */
    public AnonymousSummary anonymousSummary(MeetingFocusPolicy policy, List<FocusWarning> all) {
        Map<UUID, List<FocusWarning>> byUser = counted(all.stream(), DISMISSED_OR_PENDING)
                .collect(Collectors.groupingBy(FocusWarning::getUserId));
        Map<SignalType, Integer> counts = new EnumMap<>(SignalType.class);
        byUser.values().forEach(mine -> mine.forEach(warning -> counts.merge(warning.getSignalType(), 1, Integer::sum)));

        List<FocusParticipantReport> people = participantReports.findByMeetingId(policy.getMeetingId());
        BigDecimal total = people.stream().map(person -> distraction(monitored(policy, person.getUserId()),
                        person.getMonitoredSeconds(), byUser.getOrDefault(person.getUserId(), List.of())).focusRatio())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new AnonymousSummary(people.size(), people.isEmpty() ? null
                : total.divide(BigDecimal.valueOf(people.size()), 3, RoundingMode.HALF_UP), counts);
    }

    private static FocusParticipantReport participantReport(FocusSession session, int monitoredSeconds,
                                                            int selfPausedSeconds, Distraction distraction) {
        FocusParticipantReport report = new FocusParticipantReport();
        report.setId(UUID.randomUUID());
        report.setMeetingId(session.getMeetingId());
        report.setUserId(session.getUserId());
        report.setDisplayName(session.getDisplayName());
        report.setMonitoredSeconds(monitoredSeconds);
        report.setSelfPausedSeconds(selfPausedSeconds);
        report.setFocusRatio(distraction.focusRatio());
        report.setWarningCounts(distraction.warningCounts());
        report.setDistractedSeconds(distraction.distractedSeconds());
        report.setUnavailableSignals(session.getUnavailableSignals());
        return report;
    }

    private List<Interval> monitored(MeetingFocusPolicy policy, UUID userId) {
        FocusSession session = sessions.findByMeetingIdAndUserId(policy.getMeetingId(), userId)
                .orElseThrow(() -> new IllegalStateException("Participant report without session"));
        return monitored(policy, session, selfPauses.findBySessionId(session.getId()));
    }

    private static List<Interval> monitored(MeetingFocusPolicy policy, FocusSession session,
                                            List<FocusSelfPause> pauses) {
        List<Interval> gaps = new ArrayList<>(meetingPauses(policy));
        pauses.forEach(pause -> gaps.add(new Interval(pause.getPausedAt(), pause.getResumedAt())));
        return FocusReportCalculator.subtract(FocusReportCalculator.intersect(meeting(policy),
                new Interval(session.getOpenedAt(), session.getClosedAt())), gaps);
    }

    /** Chỉ khoảng người đó bấm tạm dừng, không gồm lúc rời phòng và lúc cuộc họp PAUSED. */
    private static int selfPausedSeconds(MeetingFocusPolicy policy, List<FocusSelfPause> pauses) {
        return FocusReportCalculator.seconds(pauses.stream().filter(pause -> pause.getKind() == PauseKind.SELF)
                .flatMap(pause -> FocusReportCalculator.subtract(FocusReportCalculator.intersect(meeting(policy),
                        new Interval(pause.getPausedAt(), pause.getResumedAt())), meetingPauses(policy)).stream())
                .toList());
    }

    private static Interval meeting(MeetingFocusPolicy policy) {
        return new Interval(policy.getMeetingStartedAt(), policy.getMeetingEndedAt());
    }

    /** Các khoảng cuộc họp PAUSED; rỗng khi cuộc họp chưa kết thúc vì lúc đó chưa biết. */
    public static List<Interval> meetingPauses(MeetingFocusPolicy policy) {
        if (policy.getMeetingPauses() == null) {
            return List.of();
        }
        Instant start = policy.getMeetingStartedAt();
        return policy.getMeetingPauses().stream().map(pause -> new Interval(start.plusMillis(pause.pausedAtMs()),
                pause.resumedAtMs() == null ? policy.getMeetingEndedAt() : start.plusMillis(pause.resumedAtMs())))
                .toList();
    }

    private static Stream<FocusWarning> counted(Stream<FocusWarning> warnings, Set<WarningStatus> excluded) {
        return warnings.filter(warning -> !excluded.contains(warning.getStatus()));
    }

    private static Distraction distraction(List<Interval> monitored, int monitoredSeconds, List<FocusWarning> counted) {
        return FocusReportCalculator.distraction(monitored, monitoredSeconds, counted.stream()
                .map(warning -> new WarningSpan(warning.getSignalType(),
                        new Interval(warning.getStartedAt(), warning.getEndedAt()))).toList());
    }
}
