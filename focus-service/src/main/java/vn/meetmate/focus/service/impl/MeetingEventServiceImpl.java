package vn.meetmate.focus.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.focus.common.CloseReason;
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.MeetingStatus;
import vn.meetmate.focus.common.SessionStatus;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.entity.FocusSession;
import vn.meetmate.focus.entity.FocusSettings;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.entity.MeetingPause;
import vn.meetmate.focus.entity.Threshold;
import vn.meetmate.focus.messaging.ProcessedEventClaimer;
import vn.meetmate.focus.messaging.event.FocusPolicySnapshot;
import vn.meetmate.focus.messaging.event.MeetingEnded;
import vn.meetmate.focus.messaging.event.MeetingStarted;
import vn.meetmate.focus.messaging.event.ParticipantLeft;
import vn.meetmate.focus.repository.FocusSessionRepository;
import vn.meetmate.focus.repository.FocusSettingsRepository;
import vn.meetmate.focus.repository.MeetingFocusPolicyRepository;
import vn.meetmate.focus.service.FocusLiveStatus;
import vn.meetmate.focus.service.FocusReportBuilder;
import vn.meetmate.focus.service.FocusSessionLifecycle;
import vn.meetmate.focus.service.MeetingEventService;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * READ_COMMITTED: sau khi chờ khóa dòng chính sách phải đọc thấy phiên mà transaction giữ khóa trước đó vừa ghi.
 */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class MeetingEventServiceImpl implements MeetingEventService {
    private final ProcessedEventClaimer claimer;
    private final MeetingFocusPolicyRepository policies;
    private final FocusSettingsRepository settings;
    private final FocusSessionRepository sessions;
    private final FocusSessionLifecycle lifecycle;
    private final FocusLiveStatus liveStatus;
    private final FocusReportBuilder reports;
    private final Clock clock;

    public MeetingEventServiceImpl(ProcessedEventClaimer claimer, MeetingFocusPolicyRepository policies,
                                   FocusSettingsRepository settings, FocusSessionRepository sessions,
                                   FocusSessionLifecycle lifecycle, FocusLiveStatus liveStatus,
                                   FocusReportBuilder reports, Clock clock) {
        this.claimer = claimer;
        this.policies = policies;
        this.settings = settings;
        this.sessions = sessions;
        this.lifecycle = lifecycle;
        this.liveStatus = liveStatus;
        this.reports = reports;
        this.clock = clock;
    }

    @Override
    public boolean meetingStarted(MeetingStarted event) {
        // Đã có dòng khi meeting.ended đến trước: giữ ENDED, không mở lại cuộc họp.
        if (!claimer.claim(event) || policies.existsById(event.meetingId())) {
            return false;
        }
        policies.save(lockedPolicy(event.meetingId(), event.teamId(), event.hostId(), event.title(),
                event.startedAt(), event.focusPolicy()));
        return true;
    }

    @Override
    public boolean participantLeft(ParticipantLeft event) {
        if (!claimer.claim(event)) {
            return false;
        }
        Optional<MeetingFocusPolicy> policy = policies.findByIdForUpdate(event.meetingId());
        if (policy.isEmpty()) {
            return false;
        }
        Optional<FocusSession> open = sessions.findByMeetingIdAndUserId(event.meetingId(), event.userId())
                .filter(session -> session.getStatus() != SessionStatus.CLOSED)
                // Người đó đã vào lại phòng sau lần rời này thì phiên hiện tại là của lần vào mới.
                .filter(session -> !event.occurredAt().isBefore(session.getLastActivatedAt()));
        if (open.isEmpty()) {
            return false;
        }
        FocusLiveStatus.Counts before = liveStatus.counts(event.meetingId());
        lifecycle.close(open.get(), micros(event.occurredAt()), CloseReason.PARTICIPANT_LEFT);
        liveStatus.publishIfChanged(policy.get(), before, micros(clock.instant()));
        return true;
    }

    @Override
    public boolean meetingEnded(MeetingEnded event) {
        if (!claimer.claim(event)) {
            return false;
        }
        MeetingFocusPolicy policy = policies.findByIdForUpdate(event.meetingId())
                .orElseGet(() -> lockedPolicy(event.meetingId(), event.teamId(), event.hostId(), event.title(),
                        event.startedAt(), event.focusPolicy()));
        if (policy.getMeetingStatus() == MeetingStatus.ENDED) {
            return false;
        }
        Instant endedAt = micros(event.endedAt());
        policy.setMeetingStatus(MeetingStatus.ENDED);
        policy.setMeetingEndedAt(endedAt);
        policy.setMeetingPauses(event.pauses().stream()
                .map(pause -> new MeetingPause(pause.pausedAtMs(), pause.resumedAtMs())).toList());
        policies.save(policy);
        sessions.findByMeetingIdAndStatusNot(event.meetingId(), SessionStatus.CLOSED)
                .forEach(session -> lifecycle.close(session, endedAt, CloseReason.MEETING_ENDED));
        if (policy.isEnabled()) {
            reports.create(policy, micros(clock.instant()));
        }
        return true;
    }

    private MeetingFocusPolicy lockedPolicy(UUID meetingId, UUID teamId, UUID hostId, String title, Instant startedAt,
                                            FocusPolicySnapshot focus) {
        MeetingFocusPolicy policy = new MeetingFocusPolicy();
        policy.setMeetingId(meetingId);
        policy.setTeamId(teamId);
        policy.setHostId(hostId);
        policy.setMeetingTitle(title);
        policy.setMeetingStartedAt(micros(startedAt));
        policy.setEnabled(focus.enabled());
        policy.setLevel(focus.level());
        policy.setCameraEnabled(focus.cameraEnabled());
        policy.setEnabledSignals(focus.cameraEnabled() ? List.of(SignalType.values())
                : List.of(SignalType.S1_OFF_MEETING_APP, SignalType.S4_IDLE_SILENT));
        policy.setThresholds(thresholds(focus.level()));
        policy.setAppExceptions(focus.appExceptions());
        return policy;
    }

    /** Thiếu cấu hình là lỗi cài đặt, không phải lỗi message: retry rồi vào DLQ để phát lại sau khi sửa. */
    private Map<SignalType, Threshold> thresholds(FocusLevel level) {
        return settings.findById(FocusSettings.GLOBAL)
                .map(found -> found.getLevels().get(level))
                .orElseThrow(() -> new IllegalStateException("focus_settings has no thresholds for " + level));
    }

    /** Cột DATETIME(6) chỉ giữ tới micro giây. */
    private static Instant micros(Instant value) {
        return value.truncatedTo(ChronoUnit.MICROS);
    }
}
