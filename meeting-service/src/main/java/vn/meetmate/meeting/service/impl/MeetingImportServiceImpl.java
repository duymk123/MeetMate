package vn.meetmate.meeting.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.client.AiClient.Recording;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.client.TeamClient.InternalMember;
import vn.meetmate.meeting.client.TeamClient.MeetingDefaults;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.dto.request.ImportMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.MeetingImportService;
import vn.meetmate.meeting.service.MeetingService.CreateResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * UC-MEET-10. Gọi team-service và ai-service trước transaction; trong transaction tạo cuộc họp thẳng ở ENDED
 * (end_reason IMPORTED, không giám sát) và ghi outbox meeting.ended kèm recordingId để ai-service phiên âm.
 * endedAt là occurredAt cộng thời lượng file, không quá thời điểm hiện tại.
 */
@Service
public class MeetingImportServiceImpl implements MeetingImportService {

    private final MeetingRepository meetings;
    private final TeamClient teamClient;
    private final AiClient aiClient;
    private final OutboxWriter outbox;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public MeetingImportServiceImpl(MeetingRepository meetings, TeamClient teamClient, AiClient aiClient,
                                    OutboxWriter outbox, ObjectMapper mapper, Clock clock,
                                    PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.teamClient = teamClient;
        this.aiClient = aiClient;
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public CreateResult importMeeting(Actor actor, ImportMeetingRequest request, String idempotencyKey) {
        // P9: cùng key cùng nội dung trả cuộc họp cũ (200); cùng key khác nội dung trả 409.
        String key = MeetingServiceImpl.normalizeKey(idempotencyKey);
        String hash = key == null ? null : requestHash(request);
        if (key != null) {
            Optional<CreateResult> replay = replay(actor, key, hash);
            if (replay.isPresent()) {
                return replay.get();
            }
        }
        // E2: OpenAPI của /meetings/imports quy định CONSENT_REQUIRED là 400.
        if (!Boolean.TRUE.equals(request.consentConfirmed())) {
            throw BusinessException.withStatus(ErrorCode.CONSENT_REQUIRED, HttpStatus.BAD_REQUEST.value(),
                    "consentConfirmed: must be true");
        }
        Instant now = now();
        Instant startedAt = request.occurredAt().truncatedTo(ChronoUnit.MICROS);
        if (startedAt.isAfter(now)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "occurredAt: must not be in the future");
        }

        // Không lộ nhóm người gọi không thuộc về: NOT_FOUND như nhóm không tồn tại.
        Map<UUID, InternalMember> members = teamClient.listMembers(request.teamId()).stream()
                .collect(Collectors.toMap(InternalMember::userId, Function.identity(), (a, b) -> a,
                        LinkedHashMap::new));
        InternalMember hostMember = members.get(actor.userId());
        if (hostMember == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Team not found");
        }
        List<UUID> participantIds = request.participantIds() == null ? List.of() : request.participantIds();
        MeetingServiceImpl.requireTeamMembers(participantIds, members, actor.userId());
        MeetingDefaults defaults = teamClient.meetingDefaults(request.teamId());

        // E4: bản ghi phải của người gọi, cùng nhóm và còn READY.
        Recording recording = aiClient.recording(request.recordingId(), actor.userId());
        if (recording.status() != AiClient.RecordingStatus.READY || !actor.userId().equals(recording.ownerId())
                || !request.teamId().equals(recording.teamId())) {
            throw AiClient.notReady();
        }
        Instant endedAt = startedAt.plus(Duration.ofSeconds(recording.durationSeconds()));
        if (endedAt.isAfter(now)) {
            endedAt = now;
        }

        Meeting meeting = buildMeeting(actor, request, defaults, startedAt, endedAt, now, key, hash);
        meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), hostMember.userId(),
                MeetingServiceImpl.displayName(hostMember), ParticipantRole.HOST, true));
        new LinkedHashSet<>(participantIds).stream()
                .filter(id -> !id.equals(actor.userId()))
                .forEach(id -> meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), id,
                        MeetingServiceImpl.displayName(members.get(id)), ParticipantRole.PARTICIPANT, false)));

        try {
            return tx.execute(status -> {
                // ai-service chỉ đổi bản ghi sang USED khi nghe meeting.ended, nên kiểm thêm ở đây.
                if (meetings.existsByRecordingId(request.recordingId())) {
                    throw AiClient.notReady();
                }
                Meeting saved = meetings.saveAndFlush(meeting);
                outbox.append(KafkaTopics.MEETING_ENDED, saved.getId(), now, endedPayload(saved));
                return new CreateResult(detail(saved, saved.getParticipants().getFirst()), true);
            });
        } catch (DataIntegrityViolationException error) {
            // Request song song thua uk_meetings_idempotency hoặc uk_meetings_recording.
            if (key != null) {
                Optional<CreateResult> replay = replay(actor, key, hash);
                if (replay.isPresent()) {
                    return replay.get();
                }
            }
            if (readTx.execute(status -> meetings.existsByRecordingId(request.recordingId()))) {
                throw AiClient.notReady();
            }
            throw error;
        }
    }

    private static Meeting buildMeeting(Actor actor, ImportMeetingRequest request, MeetingDefaults defaults,
                                        Instant startedAt, Instant endedAt, Instant now, String key, String hash) {
        Meeting meeting = new Meeting();
        meeting.setId(UUID.randomUUID());
        meeting.setTeamId(request.teamId());
        meeting.setTitle(request.title());
        meeting.setHostId(actor.userId());
        meeting.setStatus(MeetingStatus.ENDED);
        meeting.setCaptureMode(CaptureMode.IMPORT);
        meeting.setStartedAt(startedAt);
        meeting.setEndedAt(endedAt);
        meeting.setEndReason(EndReason.IMPORTED);
        meeting.setRecordingId(request.recordingId());
        meeting.setImportConsentConfirmedAt(now);
        meeting.setTermsVersion(1);
        meeting.setIdempotencyKey(key);
        meeting.setRequestHash(hash);

        // BR-MEET-03: chụp giá trị của nhóm (C04, C05, C13). Cuộc họp nhập không có giám sát tập trung.
        meeting.setTeamName(defaults.teamName());
        meeting.setTimezone(defaults.timezone());
        meeting.setLlmMode(defaults.llmMode());
        meeting.setTranscriptRetentionDays(defaults.transcriptRetentionDays());
        meeting.setMinutesRetentionDays(defaults.minutesRetentionDays());
        meeting.setFocusEnabled(false);
        meeting.setFocusLevel(defaults.focusPolicy().defaultLevel());
        meeting.setCameraEnabled(false);
        List<String> exceptions = defaults.focusPolicy().appExceptions();
        meeting.setFocusAppExceptions(exceptions == null ? new ArrayList<>() : new ArrayList<>(exceptions));

        List<String> agenda = request.agenda() == null ? List.of() : request.agenda();
        for (int i = 0; i < agenda.size(); i++) {
            meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), i + 1, agenda.get(i)));
        }
        return meeting;
    }

    /** Payload meeting.ended cho cuộc họp nhập: không có bookmark, tạm dừng; focusPolicy.enabled false. */
    static Map<String, Object> endedPayload(Meeting meeting) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meeting.getId());
        fields.put("meetingVersion", meeting.getVersion());
        fields.put("teamId", meeting.getTeamId());
        fields.put("title", meeting.getTitle());
        fields.put("hostId", meeting.getHostId());
        fields.put("timezone", meeting.getTimezone());
        fields.put("captureMode", meeting.getCaptureMode().name());
        fields.put("llmMode", meeting.getLlmMode().name());
        fields.put("startedAt", meeting.getStartedAt());
        fields.put("endedAt", meeting.getEndedAt());
        fields.put("endReason", meeting.getEndReason().name());
        fields.put("transcriptRetentionDays", meeting.getTranscriptRetentionDays());
        fields.put("agenda", meeting.getAgenda().stream().map(AgendaItem::getTitle).toList());
        fields.put("participants", meeting.getParticipants().stream()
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
                .toList());
        fields.put("bookmarks", List.of());
        fields.put("pauses", List.of());
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("enabled", false);
        policy.put("level", meeting.getFocusLevel().name());
        policy.put("cameraEnabled", false);
        policy.put("appExceptions", List.copyOf(meeting.getFocusAppExceptions()));
        fields.put("focusPolicy", policy);
        fields.put("recordingId", meeting.getRecordingId());
        return fields;
    }

    private Optional<CreateResult> replay(Actor actor, String key, String hash) {
        return readTx.execute(status -> meetings.findByHostIdAndIdempotencyKey(actor.userId(), key).map(meeting -> {
            if (!hash.equals(meeting.getRequestHash()) || meeting.getCaptureMode() != CaptureMode.IMPORT) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "Idempotency-Key was already used with a different request");
            }
            return new CreateResult(detail(meeting, MeetingRules.requireHost(meeting, actor)), false);
        }));
    }

    private MeetingDetailResponse detail(Meeting meeting, MeetingParticipant viewer) {
        boolean consentRequired = meetings.countCurrentConsents(meeting.getId().toString(),
                viewer.getUserId().toString()) == 0;
        return MeetingDetailResponse.from(meeting, viewer, consentRequired);
    }

    /** SHA-256 của request dạng JSON; Instant chuẩn hóa về UTC nên cùng thời điểm khác múi giờ cho cùng hash. */
    private String requestHash(ImportMeetingRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Cannot hash import meeting request", error);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
