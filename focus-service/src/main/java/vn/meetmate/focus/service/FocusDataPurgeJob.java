package vn.meetmate.focus.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.repository.FocusParticipantReportRepository;
import vn.meetmate.focus.repository.FocusReportRepository;
import vn.meetmate.focus.repository.FocusSelfPauseRepository;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Xóa hẳn cảnh báo, giải trình, phiên và báo cáo từng người của cuộc họp đã hết hạn xử lý giải trình, chỉ giữ số liệu
 * không tên (BR-FOCUS-05, C13). Mỗi cuộc họp một transaction, nên một cuộc họp lỗi không giữ lại các cuộc họp khác.
 */
@Component
public class FocusDataPurgeJob {
    private static final Logger log = LoggerFactory.getLogger(FocusDataPurgeJob.class);
    private static final Limit BATCH = Limit.of(100);

    private final MeetingFocusPolicyRepository policies;
    private final FocusSessionRepository sessions;
    private final FocusSelfPauseRepository selfPauses;
    private final FocusWarningRepository warnings;
    private final FocusReportRepository reports;
    private final FocusParticipantReportRepository participantReports;
    private final FocusReportBuilder builder;
    private final Clock clock;
    private final TransactionTemplate tx;

    public FocusDataPurgeJob(MeetingFocusPolicyRepository policies, FocusSessionRepository sessions,
                             FocusSelfPauseRepository selfPauses, FocusWarningRepository warnings,
                             FocusReportRepository reports, FocusParticipantReportRepository participantReports,
                             FocusReportBuilder builder, Clock clock, PlatformTransactionManager transactionManager) {
        this.policies = policies;
        this.sessions = sessions;
        this.selfPauses = selfPauses;
        this.warnings = warnings;
        this.reports = reports;
        this.participantReports = participantReports;
        this.builder = builder;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Scheduled(initialDelayString = "${meetmate.retention.initial-delay-ms}",
            fixedDelayString = "${meetmate.retention.purge-delay-ms}")
    public void purgeDue() {
        Instant now = clock.instant();
        for (UUID meetingId : reports.findDueForPurge(now, BATCH)) {
            try {
                tx.executeWithoutResult(status -> purge(meetingId, now));
            } catch (RuntimeException error) {
                // Lần chạy sau thử lại. Không log message: có thể chứa dữ liệu của câu SQL.
                log.error("Cannot purge focus data of meeting {}: {}", meetingId, error.getClass().getSimpleName());
            }
        }
    }

    private void purge(UUID meetingId, Instant now) {
        MeetingFocusPolicy policy = policies.findByIdForUpdate(meetingId)
                .orElseThrow(() -> new IllegalStateException("Focus report without policy"));
        FocusReport report = reports.findById(meetingId).orElseThrow();
        if (report.getPurgedAt() != null) {
            return;
        }
        report.setAnonymousSummary(builder.anonymousSummary(policy, warnings.findByMeetingIdForUpdate(meetingId)));
        report.setPurgedAt(now);
        participantReports.deleteOfMeeting(meetingId);
        selfPauses.deleteOfMeeting(meetingId);
        sessions.deleteOfMeeting(meetingId);
        log.info("Purged focus data of meeting {}", meetingId);
    }
}
