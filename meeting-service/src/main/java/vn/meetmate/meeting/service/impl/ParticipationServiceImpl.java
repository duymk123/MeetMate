package vn.meetmate.meeting.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.config.ParticipationProperties;
import vn.meetmate.meeting.dto.request.HeartbeatRequest;
import vn.meetmate.meeting.dto.response.ConsentResponse;
import vn.meetmate.meeting.dto.response.FocusPolicyResponse;
import vn.meetmate.meeting.dto.response.JoinResultResponse;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingTermsResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingConsent;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingConsentRepository;
import vn.meetmate.meeting.repository.MeetingParticipantRepository;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.ParticipationService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Điều khoản, đồng ý, vào phòng, heartbeat, rời phòng (UC-MEET-04, UC-MEET-05). Đổi trạng thái người tham gia bằng
 * cập nhật có điều kiện và ghi outbox trong cùng transaction; chỉ bên đổi được dòng mới phát sự kiện.
 */
@Service
public class ParticipationServiceImpl implements ParticipationService {
    private static final Logger log = LoggerFactory.getLogger(ParticipationServiceImpl.class);
    static final String AUDIO_WS_PATH = "/ws/audio";

    /** participant.left.reason (docs/kafka/events.md). */
    enum LeftReason { LEFT, CONNECTION_TIMEOUT, REMOVED }

    private final MeetingAudioRetention retention;
    private final MeetingRepository meetings;
    private final MeetingParticipantRepository participants;
    private final MeetingConsentRepository consents;
    private final MeetingTermsBuilder termsBuilder;
    private final OutboxWriter outbox;
    private final ParticipationProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public ParticipationServiceImpl(MeetingRepository meetings, MeetingParticipantRepository participants,
                                    MeetingConsentRepository consents, MeetingTermsBuilder termsBuilder,
                                    OutboxWriter outbox, ParticipationProperties properties, Clock clock,
                                    PlatformTransactionManager transactionManager, MeetingAudioRetention retention) {
        this.retention = retention;
        this.meetings = meetings;
        this.participants = participants;
        this.consents = consents;
        this.termsBuilder = termsBuilder;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public MeetingTermsResponse getTerms(Actor actor, UUID meetingId) {
        retention.refresh(actor, meetingId);
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireInvited(meeting, actor);
            ConsentResponse myConsent = currentConsent(meeting, actor.userId()).map(ConsentResponse::from)
                    .orElse(null);
            return new MeetingTermsResponse(meeting.getId(), meeting.getTermsVersion(), meeting.getCaptureMode(),
                    meeting.getLlmMode(), focusPolicy(meeting), termsBuilder.build(meeting), myConsent);
        });
    }

    @Override
    public ConsentResponse consent(Actor actor, UUID meetingId, int termsVersion) {
        retention.refresh(actor, meetingId);
        Instant now = now();
        try {
            return tx.execute(status -> {
                // Khóa chia sẻ: lần sửa chính sách chờ transaction này, không có đồng ý ghi theo version vừa bị thay.
                Meeting meeting = findMeetingForShare(meetingId);
                MeetingRules.requireInvited(meeting, actor);
                if (MeetingRules.isFinished(meeting)) {
                    throw MeetingRules.invalidState(meeting.getStatus());
                }
                if (termsVersion != meeting.getTermsVersion()) {
                    throw new BusinessException(ErrorCode.TERMS_OUTDATED,
                            "Terms changed, reload the current terms");
                }
                // Gửi lặp cùng termsVersion trả đồng ý cũ (OpenAPI giveConsent).
                Optional<MeetingConsent> existing = currentConsent(meeting, actor.userId());
                if (existing.isPresent()) {
                    return ConsentResponse.from(existing.get());
                }
                MeetingConsent consent = new MeetingConsent(UUID.randomUUID(), meetingId, actor.userId(),
                        termsVersion, termsBuilder.build(meeting), now);
                return ConsentResponse.from(consents.saveAndFlush(consent));
            });
        } catch (DataIntegrityViolationException error) {
            // Hai request song song cùng người cùng version: bên thua uk_meeting_consents_version trả bản đã lưu.
            return readTx.execute(status -> consents
                    .findByMeetingIdAndUserIdAndTermsVersion(meetingId, actor.userId(), termsVersion)
                    .map(ConsentResponse::from)
                    .orElseThrow(() -> error));
        }
    }

    @Override
    public JoinResultResponse join(Actor actor, UUID meetingId) {
        retention.refresh(actor, meetingId);
        Instant now = now();
        return tx.execute(status -> {
            // Khóa chia sẻ: kết thúc hoặc sửa chính sách chờ transaction này, không ai vào phòng cuộc họp vừa kết thúc.
            Meeting meeting = findMeetingForShare(meetingId);
            MeetingParticipant participant = MeetingRules.requireInvited(meeting, actor);
            if (MeetingRules.isFinished(meeting)) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            if (currentConsent(meeting, actor.userId()).isEmpty()) {
                throw new BusinessException(ErrorCode.CONSENT_REQUIRED, "Consent to the current terms is required");
            }
            if (meeting.getStatus() == MeetingStatus.SCHEDULED) {
                // V06: vào phòng được từ 30 phút trước giờ hẹn, như lúc chủ trì bắt đầu được.
                Instant opensAt = meeting.getScheduledStartAt().minus(MeetingDetailResponse.OPENS_BEFORE_START);
                if (now.isBefore(opensAt)) {
                    throw new BusinessException(ErrorCode.MEETING_NOT_OPEN_YET, "Meeting is not open yet",
                            Map.of("opensAt", opensAt));
                }
            }

            UUID participantId = participant.getId();
            String displayName = participant.getDisplayName();
            MeetingStatus meetingStatus = meeting.getStatus();
            if (participant.getStatus() == ParticipantStatus.JOINED) {
                // Vào lại khi đang JOINED (nối lại sau mất mạng): trả 200, chỉ ghi heartbeat, không phát sự kiện.
                participants.touchHeartbeat(participantId, now);
            } else if (participants.markJoined(participantId, now) == 1) {
                outbox.append(KafkaTopics.PARTICIPANT_JOINED, meetingId, now,
                        joinedPayload(meetingId, actor.userId(), displayName, meetingStatus));
            }

            // Cập nhật có điều kiện đã xóa persistence context: đọc lại để response có trạng thái mới.
            Meeting reloaded = findMeeting(meetingId);
            MeetingParticipant viewer = MeetingRules.requireInvited(reloaded, actor);
            MeetingDetailResponse detail = MeetingDetailResponse.from(reloaded, viewer, false);
            boolean sendsAudio = viewer.isSendsAudio();
            return new JoinResultResponse(detail, sendsAudio, sendsAudio ? AUDIO_WS_PATH : null,
                    topics(meetingId), properties.heartbeatIntervalSeconds());
        });
    }

    @Override
    public void heartbeat(Actor actor, UUID meetingId, HeartbeatRequest media) {
        Instant now = now();
        tx.executeWithoutResult(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingParticipant participant = MeetingRules.requireInvited(meeting, actor);
            if (MeetingRules.isFinished(meeting)) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            UUID participantId = participant.getId();
            MeetingStatus meetingStatus = meeting.getStatus();
            // Không JOINED (đã rời, hoặc scheduler vừa chuyển LEFT vì quá hạn): desktop gọi /join để vào lại.
            if (participant.getStatus() != ParticipantStatus.JOINED
                    || participants.touchHeartbeat(participantId, now) == 0) {
                throw new BusinessException(ErrorCode.INVALID_STATE, "Participant is not in the meeting room");
            }
            // Chỉ phát khi thật sự đổi: heartbeat 30 giây một lần mang cùng trạng thái thì im.
            if (media != null && participants.updateMedia(participantId, media.micOn(), media.cameraOn()) == 1) {
                outbox.append(KafkaTopics.PARTICIPANT_MEDIA_CHANGED, meetingId, now,
                        mediaPayload(meetingId, actor.userId(), media, meetingStatus));
            }
        });
    }

    @Override
    public void leave(Actor actor, UUID meetingId) {
        Instant now = now();
        tx.executeWithoutResult(status -> {
            Meeting meeting = findMeetingForShare(meetingId);
            MeetingParticipant participant = MeetingRules.requireInvited(meeting, actor);
            if (participant.getStatus() != ParticipantStatus.JOINED) {
                return; // Đã LEFT hoặc chưa vào: vẫn 204, không phát sự kiện.
            }
            if (participants.markLeft(participant.getId(), now) == 1 && !MeetingRules.isFinished(meeting)) {
                // Cuộc họp đã kết thúc thì chỉ đổi trạng thái: meeting.ended đã đủ (docs/kafka/events.md).
                outbox.append(KafkaTopics.PARTICIPANT_LEFT, meetingId, now,
                        leftPayload(meetingId, actor.userId(), LeftReason.LEFT, meeting.getStatus()));
            }
        });
    }

    @Override
    public List<ParticipantResponse> listParticipants(Actor actor, UUID meetingId) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireInvited(meeting, actor);
            return MeetingRules.activeParticipants(meeting).stream()
                    .sorted(MeetingDetailResponse.INVITEE_ORDER)
                    .map(ParticipantResponse::from)
                    .toList();
        });
    }

    @Override
    public int expireStaleParticipants() {
        Instant now = now();
        Instant cutoff = now.minus(Duration.ofSeconds(properties.heartbeatTimeoutSeconds()));
        List<String> ids = readTx.execute(status -> participants.findTimedOutIds(
                LocalDateTime.ofInstant(cutoff, ZoneOffset.UTC), properties.timeoutBatchSize()));
        int expired = 0;
        for (String id : ids) {
            try {
                // Mỗi người một transaction: một dòng lỗi không làm hỏng cả lượt.
                if (Boolean.TRUE.equals(tx.execute(status -> expire(UUID.fromString(id), cutoff, now)))) {
                    expired++;
                }
            } catch (RuntimeException error) {
                log.warn("Cannot expire participant {}: {}", id, error.getClass().getSimpleName());
            }
        }
        return expired;
    }

    /** UC-MEET-05 A4: JOINED sang LEFT, phát participant.left lý do CONNECTION_TIMEOUT. */
    private boolean expire(UUID participantId, Instant cutoff, Instant now) {
        Optional<MeetingParticipant> found = participants.findById(participantId);
        if (found.isEmpty()) {
            return false;
        }
        MeetingParticipant participant = found.get();
        UUID userId = participant.getUserId();
        Meeting meeting = findMeetingForShare(participant.getMeeting().getId());
        if (MeetingRules.isFinished(meeting)) {
            return false;
        }
        MeetingStatus meetingStatus = meeting.getStatus();
        // Kiểm lại hạn trong câu UPDATE: heartbeat vừa tới thì thắng scheduler.
        if (participants.markTimedOut(participantId, cutoff, now) == 0) {
            return false;
        }
        outbox.append(KafkaTopics.PARTICIPANT_LEFT, meeting.getId(), now,
                leftPayload(meeting.getId(), userId, LeftReason.CONNECTION_TIMEOUT, meetingStatus));
        return true;
    }

    private Optional<MeetingConsent> currentConsent(Meeting meeting, UUID userId) {
        return consents.findByMeetingIdAndUserIdAndTermsVersion(meeting.getId(), userId, meeting.getTermsVersion());
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetings.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }

    private Meeting findMeetingForShare(UUID meetingId) {
        return meetings.findByIdForShare(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }

    private static FocusPolicyResponse focusPolicy(Meeting meeting) {
        return new FocusPolicyResponse(meeting.isFocusEnabled(), meeting.getFocusLevel(), meeting.isCameraEnabled(),
                List.copyOf(meeting.getFocusAppExceptions()));
    }

    /** UC-MEET-05 bước 4: topic STOMP của phòng họp. */
    static List<String> topics(UUID meetingId) {
        return List.of("/topic/meetings/" + meetingId + "/transcript", "/topic/meetings/" + meetingId + "/state");
    }

    /** Payload participant.joined. */
    private static Map<String, Object> joinedPayload(UUID meetingId, UUID userId, String displayName,
                                                     MeetingStatus meetingStatus) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meetingId);
        fields.put("userId", userId);
        fields.put("displayName", displayName);
        fields.put("meetingStatus", meetingStatus.name());
        return fields;
    }

    /** Payload participant.media-changed. */
    private static Map<String, Object> mediaPayload(UUID meetingId, UUID userId, HeartbeatRequest media,
                                                    MeetingStatus meetingStatus) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meetingId);
        fields.put("userId", userId);
        fields.put("micOn", media.micOn());
        fields.put("cameraOn", media.cameraOn());
        fields.put("meetingStatus", meetingStatus.name());
        return fields;
    }

    /** Payload participant.left. */
    static Map<String, Object> leftPayload(UUID meetingId, UUID userId, LeftReason reason,
                                                   MeetingStatus meetingStatus) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meetingId);
        fields.put("userId", userId);
        fields.put("reason", reason.name());
        fields.put("meetingStatus", meetingStatus.name());
        return fields;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
