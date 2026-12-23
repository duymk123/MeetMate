package vn.meetmate.meeting.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.config.LifecycleProperties;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.MeetingPause;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingParticipantRepository;
import vn.meetmate.meeting.repository.MeetingPauseRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MeetingRepository.BookmarkRow;
import vn.meetmate.meeting.service.MeetingLifecycleService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Bắt đầu, tạm dừng, tiếp tục, kết thúc cuộc họp. Mỗi lần chuyển trạng thái là một cập nhật có điều kiện trên
 * meetings (tăng version) và ghi outbox trong cùng transaction: chỉ bên đổi được dòng mới phát sự kiện, và
 * meetingVersion của sự kiện là version sau thay đổi (docs/kafka/events.md, mục meeting-service).
 */
@Service
public class MeetingLifecycleServiceImpl implements MeetingLifecycleService {
    private static final Logger log = LoggerFactory.getLogger(MeetingLifecycleServiceImpl.class);

    private final MeetingAudioRetention retention;
    private final MeetingRepository meetings;
    private final MeetingParticipantRepository participants;
    private final MeetingPauseRepository pauses;
    private final MeetingConsentRepository consents;
    private final OutboxWriter outbox;
    private final CallRooms callRooms;
    private final LifecycleProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public MeetingLifecycleServiceImpl(MeetingRepository meetings, MeetingParticipantRepository participants,
                                       MeetingPauseRepository pauses, MeetingConsentRepository consents,
                                       OutboxWriter outbox, CallRooms callRooms,
                                       LifecycleProperties properties, Clock clock,
                                       PlatformTransactionManager transactionManager, MeetingAudioRetention retention) {
        this.retention = retention;
        this.meetings = meetings;
        this.participants = participants;
        this.pauses = pauses;
        this.consents = consents;
        this.outbox = outbox;
        this.callRooms = callRooms;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public MeetingDetailResponse start(Actor actor, UUID meetingId) {
        retention.beforeStart(actor, meetingId);
        Instant now = now();
        return tx.execute(status -> {
            Meeting meeting = meetings.findByIdForUpdate(meetingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
            MeetingParticipant host = MeetingRules.requireHost(meeting, actor);
            if (meeting.getStatus() != MeetingStatus.SCHEDULED) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            // BR-MEET-07, V06: bắt đầu được từ 30 phút trước giờ hẹn.
            Instant opensAt = meeting.getScheduledStartAt().minus(MeetingDetailResponse.OPENS_BEFORE_START);
            if (now.isBefore(opensAt)) {
                throw new BusinessException(ErrorCode.MEETING_NOT_OPEN_YET, "Meeting is not open yet",
                        Map.of("opensAt", opensAt));
            }
            // BR-MEET-06: chủ trì cũng phải đồng ý termsVersion hiện tại.
            if (!hasCurrentConsent(meeting, actor.userId())) {
                throw new BusinessException(ErrorCode.CONSENT_REQUIRED, "Consent to the current terms is required");
            }
            if (host.getStatus() != ParticipantStatus.JOINED) {
                throw new BusinessException(ErrorCode.HOST_NOT_JOINED, "Host must join the meeting room first");
            }
            // C15 V07: autoEndAt cố định từ startedAt, tính cả thời gian PAUSED (BR-MEET-08).
            Instant autoEndAt = now.plus(Duration.ofMinutes(properties.maxDurationMinutes()));
            if (meetings.start(meetingId, now, autoEndAt) == 0) {
                throw MeetingRules.invalidState(findMeeting(meetingId).getStatus());
            }
            Meeting started = findMeeting(meetingId);
            outbox.append(KafkaTopics.MEETING_STARTED, meetingId, now, startedPayload(started));
            return detail(started, actor, null);
        });
    }

    @Override
    public MeetingDetailResponse pause(Actor actor, UUID meetingId) {
        Instant now = now();
        return tx.execute(status -> {
            Meeting meeting = loadForHost(actor, meetingId, MeetingStatus.LIVE);
            long offsetMs = offsetMs(meeting, now);
            if (meetings.changeStatus(meetingId, MeetingStatus.LIVE, MeetingStatus.PAUSED, now) == 0) {
                throw MeetingRules.invalidState(findMeeting(meetingId).getStatus());
            }
            Meeting paused = findMeeting(meetingId);
            pauses.saveAndFlush(new MeetingPause(UUID.randomUUID(), paused, offsetMs, actor.userId()));
            outbox.append(KafkaTopics.MEETING_PAUSED, meetingId, now,
                    pausePayload(paused, offsetMs, actor.userId()));
            // Đọc lại để pauses của response có khoảng vừa mở.
            return detail(reloadMeeting(meetingId), actor, null);
        });
    }

    @Override
    public MeetingDetailResponse resume(Actor actor, UUID meetingId) {
        Instant now = now();
        return tx.execute(status -> {
            Meeting meeting = loadForHost(actor, meetingId, MeetingStatus.PAUSED);
            long offsetMs = offsetMs(meeting, now);
            if (meetings.changeStatus(meetingId, MeetingStatus.PAUSED, MeetingStatus.LIVE, now) == 0) {
                throw MeetingRules.invalidState(findMeeting(meetingId).getStatus());
            }
            pauses.findByMeetingIdAndResumedAtMsIsNull(meetingId).ifPresentOrElse(open -> {
                open.setResumedAtMs(Math.max(offsetMs, open.getPausedAtMs()));
                pauses.saveAndFlush(open);
            }, () -> log.warn("Meeting {} resumed without an open pause", meetingId));
            Meeting resumed = reloadMeeting(meetingId);
            outbox.append(KafkaTopics.MEETING_RESUMED, meetingId, now,
                    pausePayload(resumed, offsetMs, actor.userId()));
            return detail(resumed, actor, null);
        });
    }

    @Override
    public MeetingDetailResponse end(Actor actor, UUID meetingId) {
        Instant now = now();
        return tx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireHost(meeting, actor);
            if (meeting.getStatus() == MeetingStatus.ENDED) {
                return detail(meeting, actor, minutesStatus(meetingId)); // E2: bấm lặp trả trạng thái hiện tại.
            }
            if (meeting.getStatus() != MeetingStatus.LIVE && meeting.getStatus() != MeetingStatus.PAUSED) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            if (!endMeeting(meetingId, EndReason.HOST_ENDED, now)) {
                // Thua scheduler tự kết thúc: đã ENDED thì trả như bấm lặp.
                Meeting current = findMeeting(meetingId);
                if (current.getStatus() != MeetingStatus.ENDED) {
                    throw MeetingRules.invalidState(current.getStatus());
                }
                return detail(current, actor, minutesStatus(meetingId));
            }
            return detail(findMeeting(meetingId), actor, null);
        });
    }

    @Override
    public int endOverdueMeetings() {
        Instant now = now();
        List<String> ids = readTx.execute(status -> meetings.findDueForAutoEnd(
                LocalDateTime.ofInstant(now, ZoneOffset.UTC), properties.autoEndBatchSize()));
        int ended = 0;
        for (String id : ids) {
            try {
                // Mỗi cuộc họp một transaction: một cuộc họp lỗi không làm hỏng cả lượt.
                if (Boolean.TRUE.equals(tx.execute(status -> endMeeting(UUID.fromString(id),
                        EndReason.MAX_DURATION, now)))) {
                    ended++;
                }
            } catch (RuntimeException error) {
                log.warn("Cannot auto-end meeting {}: {}", id, error.getClass().getSimpleName());
            }
        }
        return ended;
    }

    /**
     * UC-MEET-09 bước 2: LIVE hoặc PAUSED sang ENDED, người JOINED sang LEFT (không phát participant.left), ghi
     * outbox meeting.ended. Khoảng tạm dừng còn mở giữ resumedAtMs null. Trả false khi cuộc họp đã đổi trạng thái.
     * Phải chạy trong transaction của bên gọi; TeamMembershipServiceImpl dùng khi chủ trì rời nhóm.
     */
    boolean endMeeting(UUID meetingId, EndReason reason, Instant now) {
        if (meetings.end(meetingId, now, reason) == 0) {
            return false;
        }
        participants.markAllJoinedLeft(meetingId, now);
        Meeting ended = reloadMeeting(meetingId);
        outbox.append(KafkaTopics.MEETING_ENDED, meetingId, now, endedPayload(ended));
        callRooms.close(ended);
        return true;
    }

    /** Chủ trì thao tác trên cuộc họp đang ở trạng thái expected; E1 403, E2 409 INVALID_STATE. */
    private Meeting loadForHost(Actor actor, UUID meetingId, MeetingStatus expected) {
        Meeting meeting = findMeeting(meetingId);
        MeetingRules.requireHost(meeting, actor);
        if (meeting.getStatus() != expected) {
            throw MeetingRules.invalidState(meeting.getStatus());
        }
        return meeting;
    }

    private MeetingDetailResponse detail(Meeting meeting, Actor actor, MinutesStatus minutesStatus) {
        MeetingParticipant viewer = MeetingRules.requireInvited(meeting, actor);
        return MeetingDetailResponse.from(meeting, viewer, !hasCurrentConsent(meeting, actor.userId()),
                minutesStatus);
    }

    private boolean hasCurrentConsent(Meeting meeting, UUID userId) {
        return consents.findByMeetingIdAndUserIdAndTermsVersion(meeting.getId(), userId, meeting.getTermsVersion())
                .isPresent();
    }

    private MinutesStatus minutesStatus(UUID meetingId) {
        return meetings.findMinutesStatus(meetingId.toString()).map(MinutesStatus::valueOf).orElse(null);
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetings.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }

    /** Đọc lại sau cập nhật có điều kiện hoặc sau khi ghi meeting_pauses, để nạp lại các collection. */
    private Meeting reloadMeeting(UUID meetingId) {
        return findMeeting(meetingId);
    }

    /** Mốc trong cuộc họp: mili giây từ startedAt (docs/kafka/events.md, quy ước tên *Ms). */
    private static long offsetMs(Meeting meeting, Instant now) {
        return Math.max(0, Duration.between(meeting.getStartedAt(), now).toMillis());
    }

    /** Trường chung của meeting.started, meeting.ended (không có teamName). */
    private static Map<String, Object> lifecycleFields(Meeting meeting) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meeting.getId());
        fields.put("meetingVersion", meeting.getVersion());
        fields.put("teamId", meeting.getTeamId());
        fields.put("title", meeting.getTitle());
        fields.put("hostId", meeting.getHostId());
        fields.put("timezone", meeting.getTimezone());
        return fields;
    }

    /** Payload meeting.started. participants: người được mời trừ REMOVED. */
    private static Map<String, Object> startedPayload(Meeting meeting) {
        Map<String, Object> fields = lifecycleFields(meeting);
        fields.put("startedAt", meeting.getStartedAt());
        fields.put("autoEndAt", meeting.getAutoEndAt());
        fields.put("captureMode", meeting.getCaptureMode().name());
        fields.put("llmMode", meeting.getLlmMode().name());
        fields.put("focusPolicy", focusPolicy(meeting));
        fields.put("participants", participants(meeting, p -> p.getStatus() != ParticipantStatus.REMOVED));
        return fields;
    }

    /** Payload meeting.paused, meeting.resumed. */
    private static Map<String, Object> pausePayload(Meeting meeting, long offsetMs, UUID changedBy) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meeting.getId());
        fields.put("meetingVersion", meeting.getVersion());
        fields.put("offsetMs", offsetMs);
        fields.put("changedBy", changedBy);
        return fields;
    }

    /**
     * Payload meeting.ended. participants: người chưa REMOVED, cộng người bị REMOVED sau startedAt vì họ có thể đã
     * nói trong cuộc họp và AI cần tên để nhận người nói.
     */
    private Map<String, Object> endedPayload(Meeting meeting) {
        Instant startedAt = meeting.getStartedAt();
        Map<String, Object> fields = lifecycleFields(meeting);
        fields.put("captureMode", meeting.getCaptureMode().name());
        fields.put("llmMode", meeting.getLlmMode().name());
        fields.put("startedAt", startedAt);
        fields.put("endedAt", meeting.getEndedAt());
        fields.put("endReason", meeting.getEndReason().name());
        fields.put("transcriptRetentionDays", meeting.getTranscriptRetentionDays());
        if (meeting.getAudioRetentionDays() != null) {
            fields.put("audioRetentionDays", meeting.getAudioRetentionDays());
        }
        fields.put("agenda", meeting.getAgenda().stream().map(AgendaItem::getTitle).toList());
        fields.put("participants", participants(meeting, p -> p.getStatus() != ParticipantStatus.REMOVED
                || (p.getRemovedAt() != null && !p.getRemovedAt().isBefore(startedAt))));
        fields.put("bookmarks", meetings.findBookmarks(meeting.getId().toString()).stream()
                .map(MeetingLifecycleServiceImpl::bookmark).toList());
        fields.put("pauses", meeting.getPauses().stream().map(p -> {
            Map<String, Object> pause = new LinkedHashMap<>();
            pause.put("pausedAtMs", p.getPausedAtMs());
            pause.put("resumedAtMs", p.getResumedAtMs());
            return pause;
        }).toList());
        fields.put("focusPolicy", focusPolicy(meeting));
        fields.put("recordingId", null);
        return fields;
    }

    private static Map<String, Object> focusPolicy(Meeting meeting) {
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("enabled", meeting.isFocusEnabled());
        policy.put("level", meeting.getFocusLevel().name());
        policy.put("cameraEnabled", meeting.isCameraEnabled());
        policy.put("appExceptions", List.copyOf(meeting.getFocusAppExceptions()));
        return policy;
    }

    /** participants[] dùng chung của meeting.started và meeting.ended, chủ trì đứng đầu. */
    private static List<Map<String, Object>> participants(Meeting meeting, Predicate<MeetingParticipant> include) {
        return meeting.getParticipants().stream()
                .filter(include)
                .sorted(MeetingDetailResponse.INVITEE_ORDER)
                .map(p -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("userId", p.getUserId());
                    row.put("displayName", p.getDisplayName());
                    row.put("role", p.getRole().name());
                    row.put("status", p.getStatus().name());
                    row.put("sendsAudio", p.isSendsAudio());
                    return row;
                })
                .toList();
    }

    private static Map<String, Object> bookmark(BookmarkRow row) {
        Map<String, Object> bookmark = new LinkedHashMap<>();
        bookmark.put("bookmarkId", UUID.fromString(row.getBookmarkId()));
        bookmark.put("offsetMs", row.getOffsetMs());
        bookmark.put("note", row.getNote());
        bookmark.put("createdBy", UUID.fromString(row.getCreatedBy()));
        return bookmark;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
