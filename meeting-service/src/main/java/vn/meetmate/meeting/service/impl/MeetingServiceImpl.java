package vn.meetmate.meeting.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.client.TeamClient.InternalMember;
import vn.meetmate.meeting.client.TeamClient.MeetingDefaults;
import vn.meetmate.meeting.client.TeamClient.TeamFocusPolicy;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.dto.request.CreateMeetingRequest;
import vn.meetmate.meeting.dto.request.FocusPolicyInput;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.service.MeetingService;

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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Cuộc họp. Gọi team-service ngoài transaction, rồi ghi meetings, meeting_participants, agenda_items và outbox
 * trong một transaction (mục 9.14 COMMON-ARCHITECTURE).
 */
@Service
public class MeetingServiceImpl implements MeetingService {
    /** UC-MEET-01: giờ bắt đầu không sớm hơn hiện tại 5 phút. */
    static final Duration START_TOLERANCE = Duration.ofMinutes(5);
    static final int DEFAULT_DURATION_MINUTES = 60;
    private static final int DISPLAY_NAME_MAX = 50;
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private final MeetingRepository meetings;
    private final TeamClient teamClient;
    private final OutboxWriter outbox;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public MeetingServiceImpl(MeetingRepository meetings, TeamClient teamClient, OutboxWriter outbox,
                              ObjectMapper mapper, Clock clock, PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.teamClient = teamClient;
        this.outbox = outbox;
        this.mapper = mapper;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public CreateResult create(Actor actor, CreateMeetingRequest request, String idempotencyKey) {
        // P9: cùng key cùng nội dung trả cuộc họp cũ (200); cùng key khác nội dung trả 409.
        String key = normalizeKey(idempotencyKey);
        String hash = key == null ? null : requestHash(request);
        if (key != null) {
            Optional<CreateResult> replay = replay(actor, key, hash);
            if (replay.isPresent()) {
                return replay.get();
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean startImmediately = request.scheduledStartAt() == null;
        Instant start = startImmediately ? now : request.scheduledStartAt().truncatedTo(ChronoUnit.MICROS);
        if (start.isBefore(now.minus(START_TOLERANCE))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "scheduledStartAt: must not be more than 5 minutes in the past");
        }

        // E1: không lộ nhóm người gọi không thuộc về, trả NOT_FOUND như nhóm không tồn tại.
        Map<UUID, InternalMember> members = teamClient.listMembers(request.teamId()).stream()
                .collect(Collectors.toMap(InternalMember::userId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        InternalMember hostMember = members.get(actor.userId());
        if (hostMember == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Team not found");
        }
        MeetingDefaults defaults = teamClient.meetingDefaults(request.teamId());
        List<InternalMember> invitees = resolveInvitees(request.inviteeIds(), members, hostMember);

        Meeting meeting = buildMeeting(actor, request, defaults, start, key, hash);
        CaptureMode captureMode = meeting.getCaptureMode();
        for (InternalMember invitee : invitees) {
            boolean isHost = invitee == hostMember;
            // C02: HOST_LOOPBACK và ROOM chỉ máy chủ trì gửi audio.
            boolean sendsAudio = captureMode == CaptureMode.PER_DEVICE || isHost;
            meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), invitee.userId(),
                    displayName(invitee), isHost ? ParticipantRole.HOST : ParticipantRole.PARTICIPANT, sendsAudio));
        }

        try {
            return tx.execute(status -> {
                Meeting saved = meetings.saveAndFlush(meeting);
                outbox.append(KafkaTopics.MEETING_SCHEDULED, saved.getId(), now,
                        scheduledPayload(saved, startImmediately));
                MeetingParticipant host = saved.getParticipants().getFirst();
                return new CreateResult(MeetingDetailResponse.from(saved, host, true), true);
            });
        } catch (DataIntegrityViolationException error) {
            // Request song song cùng key thua uk_meetings_idempotency: trả cuộc họp của request thắng.
            if (key != null) {
                Optional<CreateResult> replay = replay(actor, key, hash);
                if (replay.isPresent()) {
                    return replay.get();
                }
            }
            throw error;
        }
    }

    private Optional<CreateResult> replay(Actor actor, String key, String hash) {
        return readTx.execute(status -> meetings.findByHostIdAndIdempotencyKey(actor.userId(), key).map(meeting -> {
            if (!hash.equals(meeting.getRequestHash())) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "Idempotency-Key was already used with a different request");
            }
            MeetingParticipant viewer = meeting.getParticipants().stream()
                    .filter(p -> p.getUserId().equals(actor.userId()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Host missing from meeting " + meeting.getId()));
            boolean consentRequired = meetings.countCurrentConsents(meeting.getId().toString(),
                    actor.userId().toString()) == 0;
            return new CreateResult(MeetingDetailResponse.from(meeting, viewer, consentRequired), false);
        }));
    }

    /**
     * Chủ trì luôn đứng đầu. Bỏ trống là mời mọi thành viên; có danh sách thì mọi người phải là thành viên
     * (BR-MEET-02, E2).
     */
    private static List<InternalMember> resolveInvitees(List<UUID> inviteeIds, Map<UUID, InternalMember> members,
                                                        InternalMember host) {
        List<InternalMember> result = new ArrayList<>();
        result.add(host);
        if (inviteeIds == null || inviteeIds.isEmpty()) {
            members.values().stream().filter(member -> member != host).forEach(result::add);
            return result;
        }
        Set<UUID> requested = new LinkedHashSet<>(inviteeIds);
        requested.remove(host.userId());
        List<UUID> notMembers = requested.stream().filter(id -> !members.containsKey(id)).toList();
        if (!notMembers.isEmpty()) {
            throw new BusinessException(ErrorCode.INVITEE_NOT_TEAM_MEMBER, "Some invitees are not team members",
                    Map.of("userIds", notMembers));
        }
        requested.forEach(id -> result.add(members.get(id)));
        return result;
    }

    private Meeting buildMeeting(Actor actor, CreateMeetingRequest request, MeetingDefaults defaults, Instant start,
                                 String key, String hash) {
        Meeting meeting = new Meeting();
        meeting.setId(UUID.randomUUID());
        meeting.setTeamId(request.teamId());
        meeting.setTitle(request.title());
        meeting.setDescription(blankToNull(request.description()));
        meeting.setHostId(actor.userId());
        meeting.setScheduledStartAt(start);
        meeting.setExpectedDurationMinutes(request.expectedDurationMinutes() == null
                ? DEFAULT_DURATION_MINUTES : request.expectedDurationMinutes());
        meeting.setExternalMeetingUrl(blankToNull(request.externalMeetingUrl()));
        meeting.setCaptureMode(request.captureMode() == null ? CaptureMode.PER_DEVICE : request.captureMode());
        meeting.setTermsVersion(1);
        meeting.setIdempotencyKey(key);
        meeting.setRequestHash(hash);

        // BR-MEET-03: chụp giá trị của nhóm (C04, C05, C13).
        meeting.setTeamName(defaults.teamName());
        meeting.setTimezone(defaults.timezone());
        meeting.setLlmMode(defaults.llmMode());
        meeting.setTranscriptRetentionDays(defaults.transcriptRetentionDays());
        meeting.setMinutesRetentionDays(defaults.minutesRetentionDays());
        applyFocusPolicy(meeting, request.focusPolicy(), defaults.focusPolicy());

        List<String> agenda = request.agenda() == null ? List.of() : request.agenda();
        for (int i = 0; i < agenda.size(); i++) {
            meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), i + 1, agenda.get(i)));
        }
        return meeting;
    }

    /** UC-FOCUS-01: trường bỏ trống lấy theo nhóm, camera mặc định tắt và chỉ bật khi nhóm cho phép (E3). */
    private static void applyFocusPolicy(Meeting meeting, FocusPolicyInput input, TeamFocusPolicy team) {
        boolean enabled = input != null && input.enabled() != null ? input.enabled() : team.focusEnabledByDefault();
        FocusLevel level = input != null && input.level() != null ? input.level() : team.defaultLevel();
        boolean camera = input != null && Boolean.TRUE.equals(input.cameraEnabled());
        if (camera && !team.cameraAllowed()) {
            throw new BusinessException(ErrorCode.CAMERA_NOT_ALLOWED_BY_TEAM, "Team policy does not allow camera");
        }
        if (camera && !enabled) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "focusPolicy.cameraEnabled: requires focus monitoring to be enabled");
        }
        meeting.setFocusEnabled(enabled);
        meeting.setFocusLevel(level);
        meeting.setCameraEnabled(camera);
        meeting.setFocusAppExceptions(team.appExceptions() == null ? new ArrayList<>() : new ArrayList<>(team.appExceptions()));
    }

    /** Payload meeting.scheduled theo docs/kafka/events.md. inviteeIds gồm cả chủ trì. */
    private static Map<String, Object> scheduledPayload(Meeting meeting, boolean startImmediately) {
        MeetingParticipant host = meeting.getParticipants().getFirst();
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meeting.getId());
        fields.put("meetingVersion", meeting.getVersion());
        fields.put("teamId", meeting.getTeamId());
        fields.put("teamName", meeting.getTeamName());
        fields.put("title", meeting.getTitle());
        fields.put("hostId", meeting.getHostId());
        fields.put("hostName", host.getDisplayName());
        fields.put("scheduledStartAt", meeting.getScheduledStartAt());
        fields.put("expectedDurationMinutes", meeting.getExpectedDurationMinutes());
        fields.put("timezone", meeting.getTimezone());
        fields.put("inviteeIds", meeting.getParticipants().stream().map(MeetingParticipant::getUserId).toList());
        fields.put("captureMode", meeting.getCaptureMode().name());
        fields.put("focusEnabled", meeting.isFocusEnabled());
        fields.put("termsVersion", meeting.getTermsVersion());
        fields.put("externalMeetingUrl", meeting.getExternalMeetingUrl());
        fields.put("startImmediately", startImmediately);
        return fields;
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.strip();
        if (!UUID_PATTERN.matcher(trimmed).matches()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Idempotency-Key: must be a UUID");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** SHA-256 của request dạng JSON; Instant chuẩn hóa về UTC nên cùng thời điểm khác múi giờ cho cùng hash. */
    private String requestHash(CreateMeetingRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(mapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Cannot hash create meeting request", error);
        }
    }

    private static String displayName(InternalMember member) {
        String name = member.displayName() == null ? "" : member.displayName().strip();
        return name.length() <= DISPLAY_NAME_MAX ? name : name.substring(0, DISPLAY_NAME_MAX);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
