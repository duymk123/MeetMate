package vn.meetmate.meeting.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.client.TeamClient.InternalMember;
import vn.meetmate.meeting.client.TeamClient.MeetingDefaults;
import vn.meetmate.meeting.client.TeamClient.TeamFocusPolicy;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.FocusLevel;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.dto.request.CreateMeetingRequest;
import vn.meetmate.meeting.dto.request.FocusPolicyInput;
import vn.meetmate.meeting.dto.request.MeetingListRequest;
import vn.meetmate.meeting.dto.request.UpdateMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingSummaryResponse;
import vn.meetmate.meeting.entity.AgendaItem;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingListFilter;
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
import java.util.Objects;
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
    /** UC-MEET-03 A4, OpenAPI Size: danh sách cuộc họp tối đa 50 một trang. */
    static final int MAX_LIST_PAGE_SIZE = 50;
    /** OpenAPI TitleQuery: maxLength 100. */
    static final int TITLE_QUERY_MAX = 100;
    /** OpenAPI listTeamMeetings: sort cho phép scheduledStartAt, createdAt; mặc định scheduledStartAt,asc. */
    static final List<String> LIST_SORT_PROPERTIES = List.of("scheduledStartAt", "createdAt");
    static final Sort DEFAULT_LIST_SORT = Sort.by(Sort.Direction.ASC, "scheduledStartAt");
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private final MeetingRepository meetings;
    private final TeamClient teamClient;
    private final OutboxWriter outbox;
    private final CallRooms callRooms;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public MeetingServiceImpl(MeetingRepository meetings, TeamClient teamClient, OutboxWriter outbox,
                              CallRooms callRooms, ObjectMapper mapper, Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.teamClient = teamClient;
        this.outbox = outbox;
        this.callRooms = callRooms;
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

        Instant now = now();
        boolean startImmediately = request.scheduledStartAt() == null;
        Instant start = startImmediately ? now : request.scheduledStartAt().truncatedTo(ChronoUnit.MICROS);
        requireStartNotInPast(start, now);
        requireValidCall(orDefault(request.callMode(), CallMode.EXTERNAL),
                orDefault(request.captureMode(), CaptureMode.PER_DEVICE), blankToNull(request.externalMeetingUrl()));

        // E1: không lộ nhóm người gọi không thuộc về, trả NOT_FOUND như nhóm không tồn tại.
        Map<UUID, InternalMember> members = membersById(request.teamId());
        InternalMember hostMember = members.get(actor.userId());
        if (hostMember == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Team not found");
        }
        MeetingDefaults defaults = teamClient.meetingDefaults(request.teamId());
        List<InternalMember> invitees = resolveInvitees(request.inviteeIds(), members, hostMember);

        Meeting meeting = buildMeeting(actor, request, defaults, start, key, hash);
        for (InternalMember invitee : invitees) {
            boolean isHost = invitee == hostMember;
            meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), invitee.userId(), displayName(invitee),
                    isHost ? ParticipantRole.HOST : ParticipantRole.PARTICIPANT,
                    sendsAudio(meeting.getCaptureMode(), isHost)));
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

    @Override
    public MeetingDetailResponse update(Actor actor, UUID meetingId, UpdateMeetingRequest request) {
        // Kiểm quyền, trạng thái, version trước khi gọi team-service; transaction ghi kiểm lại lần nữa.
        Meeting snapshot = readTx.execute(status -> loadEditable(actor, meetingId, request.version()));
        Map<UUID, InternalMember> members = null;
        if (request.inviteeIds() != null) {
            members = membersById(snapshot.getTeamId());
            requireTeamMembers(request.inviteeIds(), members, actor.userId());
        }
        FocusPolicyInput focus = request.focusPolicy();
        boolean turnsCameraOn = focus != null && Boolean.TRUE.equals(focus.cameraEnabled()) && !snapshot.isCameraEnabled();
        if (turnsCameraOn && !teamClient.meetingDefaults(snapshot.getTeamId()).focusPolicy().cameraAllowed()) {
            throw new BusinessException(ErrorCode.CAMERA_NOT_ALLOWED_BY_TEAM, "Team policy does not allow camera");
        }

        Instant now = now();
        Map<UUID, InternalMember> teamMembers = members;
        return tx.execute(status -> {
            Meeting meeting = loadEditable(actor, meetingId, request.version());
            MeetingParticipant host = requireHost(meeting, actor);
            List<String> changed = new ArrayList<>();
            Instant previousStart = null;

            if (request.title() != null && !request.title().equals(meeting.getTitle())) {
                meeting.setTitle(request.title());
                changed.add("title");
            }
            if (request.description() != null) {
                String description = blankToNull(request.description());
                if (!Objects.equals(description, meeting.getDescription())) {
                    meeting.setDescription(description);
                    changed.add("description");
                }
            }
            if (request.scheduledStartAt() != null) {
                Instant start = request.scheduledStartAt().truncatedTo(ChronoUnit.MICROS);
                if (!start.equals(meeting.getScheduledStartAt())) {
                    requireStartNotInPast(start, now);
                    previousStart = meeting.getScheduledStartAt();
                    meeting.setScheduledStartAt(start);
                    changed.add("scheduledStartAt");
                }
            }
            if (request.expectedDurationMinutes() != null
                    && request.expectedDurationMinutes() != meeting.getExpectedDurationMinutes()) {
                meeting.setExpectedDurationMinutes(request.expectedDurationMinutes());
                changed.add("expectedDurationMinutes");
            }
            if (request.agenda() != null && replaceAgenda(meeting, request.agenda())) {
                changed.add("agenda");
            }
            InviteeChange invitees = request.inviteeIds() == null ? InviteeChange.NONE
                    : changeInvitees(meeting, request.inviteeIds(), teamMembers, actor.userId(), now);
            if (!invitees.isEmpty()) {
                changed.add("inviteeIds");
            }
            boolean captureChanged = request.captureMode() != null && request.captureMode() != meeting.getCaptureMode();
            if (captureChanged) {
                meeting.setCaptureMode(request.captureMode());
                changed.add("captureMode");
            }
            boolean callChanged = request.callMode() != null && request.callMode() != meeting.getCallMode();
            if (callChanged) {
                meeting.setCallMode(request.callMode());
                changed.add("callMode");
            }
            boolean focusChanged = focus != null && changeFocusPolicy(meeting, focus);
            if (focusChanged) {
                changed.add("focusPolicy");
            }
            if (request.externalMeetingUrl() != null) {
                String url = blankToNull(request.externalMeetingUrl().orElse(null));
                if (!Objects.equals(url, meeting.getExternalMeetingUrl())) {
                    meeting.setExternalMeetingUrl(url);
                    changed.add("externalMeetingUrl");
                }
            }
            requireValidCall(meeting.getCallMode(), meeting.getCaptureMode(), meeting.getExternalMeetingUrl());

            if (changed.isEmpty()) {
                // Điều kiện phát meeting.updated: đổi ít nhất một trường. Không đổi gì thì không ghi, không tăng version.
                return detail(meeting, host);
            }
            for (MeetingParticipant participant : activeParticipants(meeting)) {
                participant.setSendsAudio(sendsAudio(meeting.getCaptureMode(), participant.getRole() == ParticipantRole.HOST));
            }
            // BR-MEET-05: đổi chính sách thì termsVersion mới, đồng ý cũ mất hiệu lực vì khác terms_version.
            boolean termsChanged = captureChanged || callChanged || focusChanged;
            if (termsChanged) {
                meeting.setTermsVersion(meeting.getTermsVersion() + 1);
            }
            // Ghi updated_at để dòng meetings luôn đổi, kể cả khi chỉ sửa agenda hoặc người được mời: version tăng
            // đúng một và meetingVersion của sự kiện tăng theo.
            meeting.setUpdatedAt(now);
            Meeting saved = meetings.saveAndFlush(meeting);
            outbox.append(KafkaTopics.MEETING_UPDATED, saved.getId(), now,
                    updatedPayload(saved, changed, previousStart, invitees, termsChanged, actor.userId()));
            // Phòng mở từ trước giờ họp (V06): có người đang gọi thì ngắt theo thay đổi vừa lưu.
            if (callChanged && saved.getCallMode() == CallMode.EXTERNAL) {
                callRooms.close(meetingId);
            } else {
                invitees.removed().forEach(userId -> callRooms.remove(saved, userId));
            }
            return detail(saved, host);
        });
    }

    @Override
    public MeetingDetailResponse cancel(Actor actor, UUID meetingId, String reason) {
        Instant now = now();
        String cancelReason = blankToNull(reason);
        return tx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            requireHost(meeting, actor);
            requireScheduled(meeting);
            // Cập nhật có điều kiện: chỉ bên chuyển được trạng thái mới phát meeting.cancelled (mục 11.2).
            if (meetings.cancel(meetingId, actor.userId(), cancelReason, now, MeetingStatus.SCHEDULED,
                    MeetingStatus.CANCELLED) == 0) {
                throw invalidState(findMeeting(meetingId).getStatus());
            }
            Meeting cancelled = findMeeting(meetingId);
            MeetingParticipant host = requireHost(cancelled, actor);
            outbox.append(KafkaTopics.MEETING_CANCELLED, cancelled.getId(), now, cancelledPayload(cancelled));
            callRooms.close(cancelled);
            return detail(cancelled, host);
        });
    }

    @Override
    public Page<MeetingSummaryResponse> listMine(Actor actor, UUID teamId, MeetingListRequest request) {
        Pageable pageable = listPageable(request);
        MeetingListFilter filter = listFilter(actor, teamId, false, request);
        return readTx.execute(status -> meetings.findSummaries(filter, pageable).map(MeetingSummaryResponse::from));
    }

    @Override
    public Page<MeetingSummaryResponse> listTeam(Actor actor, UUID teamId, MeetingListRequest request) {
        Pageable pageable = listPageable(request);
        // V10: biên bản đã phát hành xem được bởi mọi thành viên nhóm, nên cuộc họp ENDED không được mời vẫn hiện
        // (MINUTES_ONLY) khi bộ lọc trạng thái để trống hoặc có ENDED.
        boolean includeMinutesOnly = request.statuses().isEmpty() || request.statuses().contains(MeetingStatus.ENDED);
        MeetingListFilter filter = listFilter(actor, teamId, includeMinutesOnly, request);
        // Không là thành viên (kể cả nhóm không tồn tại) thì NOT_FOUND; gọi ngoài transaction.
        teamClient.getMember(teamId, actor.userId());
        return readTx.execute(status -> meetings.findSummaries(filter, pageable).map(MeetingSummaryResponse::from));
    }

    @Override
    public MeetingDetailResponse get(Actor actor, UUID meetingId) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingParticipant viewer = requireInvited(meeting, actor);
            MinutesStatus minutesStatus = meetings.findMinutesStatus(meetingId.toString())
                    .map(MinutesStatus::valueOf)
                    .orElse(null);
            boolean consentRequired = meetings.countCurrentConsents(meetingId.toString(),
                    actor.userId().toString()) == 0;
            return MeetingDetailResponse.from(meeting, viewer, consentRequired, minutesStatus);
        });
    }

    /** OpenAPI Page, Size, Sort: page từ 0, size 1 đến 50 (UC-MEET-03 A4), sort trong whitelist. */
    private static Pageable listPageable(MeetingListRequest request) {
        if (request.page() < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "page: must be greater than or equal to 0");
        }
        if (request.size() < 1 || request.size() > MAX_LIST_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "size: must be between 1 and " + MAX_LIST_PAGE_SIZE);
        }
        Sort sort = request.sort().isSorted() ? request.sort() : DEFAULT_LIST_SORT;
        for (Sort.Order order : sort) {
            if (!LIST_SORT_PROPERTIES.contains(order.getProperty())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "sort: must be one of " + String.join(", ", LIST_SORT_PROPERTIES));
            }
        }
        return PageRequest.of(request.page(), request.size(), sort);
    }

    private static MeetingListFilter listFilter(Actor actor, UUID teamId, boolean includeMinutesOnly,
                                                MeetingListRequest request) {
        if (request.from() != null && request.to() != null && !request.from().isBefore(request.to())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "from: must be before to");
        }
        String q = request.q() == null || request.q().isBlank() ? null : request.q().strip();
        if (q != null && q.length() > TITLE_QUERY_MAX) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "q: size must be at most " + TITLE_QUERY_MAX);
        }
        return new MeetingListFilter(actor.userId(), teamId, includeMinutesOnly, request.statuses(),
                request.from(), request.to(), q);
    }

    private Optional<CreateResult> replay(Actor actor, String key, String hash) {
        return readTx.execute(status -> meetings.findByHostIdAndIdempotencyKey(actor.userId(), key).map(meeting -> {
            if (!hash.equals(meeting.getRequestHash())) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
                        "Idempotency-Key was already used with a different request");
            }
            return new CreateResult(detail(meeting, requireHost(meeting, actor)), false);
        }));
    }

    private MeetingDetailResponse detail(Meeting meeting, MeetingParticipant viewer) {
        boolean consentRequired = meetings.countCurrentConsents(meeting.getId().toString(),
                viewer.getUserId().toString()) == 0;
        return MeetingDetailResponse.from(meeting, viewer, consentRequired);
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetings.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }

    /** Cuộc họp chủ trì sửa được: E1 không phải chủ trì, E2 không còn SCHEDULED, E3 version cũ. */
    private Meeting loadEditable(Actor actor, UUID meetingId, long version) {
        Meeting meeting = findMeeting(meetingId);
        requireHost(meeting, actor);
        requireScheduled(meeting);
        if (meeting.getVersion() != version) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Meeting was changed, reload and retry");
        }
        return meeting;
    }

    /** UC-MEET-03: chỉ người được mời chưa REMOVED xem được; người khác nhận 404 như cuộc họp không tồn tại. */
    private static MeetingParticipant requireInvited(Meeting meeting, Actor actor) {
        return MeetingRules.requireInvited(meeting, actor);
    }

    /** Người không được mời (hoặc đã REMOVED) nhận 404 như cuộc họp không tồn tại; người được mời khác nhận 403. */
    private static MeetingParticipant requireHost(Meeting meeting, Actor actor) {
        return MeetingRules.requireHost(meeting, actor);
    }

    private static void requireScheduled(Meeting meeting) {
        if (meeting.getStatus() != MeetingStatus.SCHEDULED) {
            throw invalidState(meeting.getStatus());
        }
    }

    private static BusinessException invalidState(MeetingStatus current) {
        return MeetingRules.invalidState(current);
    }

    private static void requireStartNotInPast(Instant start, Instant now) {
        if (start.isBefore(now.minus(START_TOLERANCE))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "scheduledStartAt: must not be more than 5 minutes in the past");
        }
    }

    /**
     * C18: gọi trong MeetMate thì mỗi máy gửi mic của mình. Thu âm hệ thống sẽ ghi cả tiếng cuộc gọi lần hai, một mic
     * cho cả phòng thì người ở xa không nghe rõ ai nói. Link ngoài chỉ có nghĩa khi họp ở ngoài.
     */
    private static void requireValidCall(CallMode callMode, CaptureMode captureMode, String externalMeetingUrl) {
        if (callMode != CallMode.IN_APP) {
            return;
        }
        if (captureMode != CaptureMode.PER_DEVICE) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "captureMode: must be PER_DEVICE when callMode is IN_APP");
        }
        if (externalMeetingUrl != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "externalMeetingUrl: must be empty when callMode is IN_APP");
        }
    }

    private static <T> T orDefault(T value, T fallback) {
        return value == null ? fallback : value;
    }

    private Map<UUID, InternalMember> membersById(UUID teamId) {
        return teamClient.listMembers(teamId).stream()
                .collect(Collectors.toMap(InternalMember::userId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    /** BR-MEET-02, UC-MEET-01 E2: mọi người được mời trừ chủ trì phải là thành viên hiện tại. */
    static void requireTeamMembers(List<UUID> inviteeIds, Map<UUID, InternalMember> members, UUID hostId) {
        List<UUID> notMembers = inviteeIds.stream().distinct()
                .filter(id -> !id.equals(hostId) && !members.containsKey(id))
                .toList();
        if (!notMembers.isEmpty()) {
            throw new BusinessException(ErrorCode.INVITEE_NOT_TEAM_MEMBER, "Some invitees are not team members",
                    Map.of("userIds", notMembers));
        }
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
        requireTeamMembers(inviteeIds, members, host.userId());
        new LinkedHashSet<>(inviteeIds).stream()
                .filter(id -> !id.equals(host.userId()))
                .forEach(id -> result.add(members.get(id)));
        return result;
    }

    /** Người được thêm và người bị bỏ sau khi sửa. */
    private record InviteeChange(List<UUID> added, List<UUID> removed) {
        static final InviteeChange NONE = new InviteeChange(List.of(), List.of());

        boolean isEmpty() {
            return added.isEmpty() && removed.isEmpty();
        }
    }

    /**
     * inviteeIds là danh sách đầy đủ sau khi sửa; chủ trì luôn được giữ. Bỏ người là chuyển REMOVED, không xóa
     * dòng; mời lại người đã REMOVED thì dùng lại dòng cũ (uk_meeting_participants_user).
     */
    private static InviteeChange changeInvitees(Meeting meeting, List<UUID> inviteeIds,
                                                Map<UUID, InternalMember> members, UUID hostId, Instant now) {
        Set<UUID> target = new LinkedHashSet<>();
        target.add(hostId);
        target.addAll(inviteeIds);
        Map<UUID, MeetingParticipant> byUser = meeting.getParticipants().stream()
                .collect(Collectors.toMap(MeetingParticipant::getUserId, Function.identity()));

        List<UUID> removed = new ArrayList<>();
        for (MeetingParticipant participant : activeParticipants(meeting)) {
            if (!target.contains(participant.getUserId())) {
                participant.setStatus(ParticipantStatus.REMOVED);
                participant.setRemovedAt(now);
                removed.add(participant.getUserId());
            }
        }
        List<UUID> added = new ArrayList<>();
        for (UUID userId : target) {
            MeetingParticipant existing = byUser.get(userId);
            if (existing != null && existing.getStatus() != ParticipantStatus.REMOVED) {
                continue;
            }
            InternalMember member = members.get(userId);
            if (existing == null) {
                meeting.addParticipant(new MeetingParticipant(UUID.randomUUID(), userId, displayName(member),
                        ParticipantRole.PARTICIPANT, true));
            } else {
                existing.setStatus(ParticipantStatus.INVITED);
                existing.setRemovedAt(null);
                existing.setDisplayName(displayName(member));
            }
            added.add(userId);
        }
        return new InviteeChange(added, removed);
    }

    /** Sửa từng mục theo thứ tự, giữ position 1..n: không xóa rồi thêm cùng position trong một lần flush. */
    private static boolean replaceAgenda(Meeting meeting, List<String> titles) {
        List<AgendaItem> items = meeting.getAgenda();
        if (items.stream().map(AgendaItem::getTitle).toList().equals(titles)) {
            return false;
        }
        for (int i = 0; i < titles.size(); i++) {
            if (i < items.size()) {
                items.get(i).setTitle(titles.get(i));
            } else {
                meeting.addAgendaItem(new AgendaItem(UUID.randomUUID(), i + 1, titles.get(i)));
            }
        }
        while (items.size() > titles.size()) {
            items.removeLast();
        }
        return true;
    }

    /** UC-FOCUS-01 khi sửa: trường bỏ trống giữ giá trị của cuộc họp. Camera chỉ dùng cho giám sát. */
    private static boolean changeFocusPolicy(Meeting meeting, FocusPolicyInput input) {
        boolean enabled = input.enabled() != null ? input.enabled() : meeting.isFocusEnabled();
        FocusLevel level = input.level() != null ? input.level() : meeting.getFocusLevel();
        boolean camera = input.cameraEnabled() != null ? input.cameraEnabled() : meeting.isCameraEnabled();
        if (camera && !enabled) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "focusPolicy.cameraEnabled: requires focus monitoring to be enabled");
        }
        if (enabled == meeting.isFocusEnabled() && level == meeting.getFocusLevel() && camera == meeting.isCameraEnabled()) {
            return false;
        }
        meeting.setFocusEnabled(enabled);
        meeting.setFocusLevel(level);
        meeting.setCameraEnabled(camera);
        return true;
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
        meeting.setCaptureMode(orDefault(request.captureMode(), CaptureMode.PER_DEVICE));
        meeting.setCallMode(orDefault(request.callMode(), CallMode.EXTERNAL));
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

    /** C02: HOST_LOOPBACK và ROOM chỉ máy chủ trì gửi audio. */
    private static boolean sendsAudio(CaptureMode mode, boolean isHost) {
        return mode == CaptureMode.PER_DEVICE || isHost;
    }

    private static List<MeetingParticipant> activeParticipants(Meeting meeting) {
        return MeetingRules.activeParticipants(meeting);
    }

    private static List<UUID> inviteeIds(Meeting meeting) {
        return activeParticipants(meeting).stream()
                .sorted(MeetingDetailResponse.INVITEE_ORDER)
                .map(MeetingParticipant::getUserId)
                .toList();
    }

    /** Trường chung của sự kiện vòng đời cuộc họp (docs/kafka/events.md). */
    private static Map<String, Object> commonFields(Meeting meeting) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meeting.getId());
        fields.put("meetingVersion", meeting.getVersion());
        fields.put("teamId", meeting.getTeamId());
        fields.put("teamName", meeting.getTeamName());
        fields.put("title", meeting.getTitle());
        fields.put("hostId", meeting.getHostId());
        fields.put("timezone", meeting.getTimezone());
        return fields;
    }

    /** Payload meeting.scheduled. inviteeIds gồm cả chủ trì. */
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

    /** Payload meeting.updated. previousScheduledStartAt chỉ có khi đổi giờ. */
    private static Map<String, Object> updatedPayload(Meeting meeting, List<String> changedFields, Instant previousStart,
                                                      InviteeChange invitees, boolean termsChanged, UUID updatedBy) {
        Map<String, Object> fields = commonFields(meeting);
        fields.put("changedFields", List.copyOf(changedFields));
        fields.put("scheduledStartAt", meeting.getScheduledStartAt());
        fields.put("previousScheduledStartAt", previousStart);
        fields.put("inviteeIds", inviteeIds(meeting));
        fields.put("addedInviteeIds", invitees.added());
        fields.put("removedInviteeIds", invitees.removed());
        fields.put("termsVersion", meeting.getTermsVersion());
        fields.put("termsChanged", termsChanged);
        fields.put("updatedBy", updatedBy);
        return fields;
    }

    /**
     * Payload meeting.updated khi hệ thống bỏ một người rời nhóm khỏi cuộc họp SCHEDULED (NEN-MEET-01, UC-TEAM-04):
     * chỉ đổi inviteeIds, updatedBy null theo docs/kafka/events.md.
     */
    static Map<String, Object> inviteeRemovedPayload(Meeting meeting, UUID removedUserId) {
        return updatedPayload(meeting, List.of("inviteeIds"), null,
                new InviteeChange(List.of(), List.of(removedUserId)), false, null);
    }

    /** Payload meeting.cancelled. */
    static Map<String, Object> cancelledPayload(Meeting meeting) {
        Map<String, Object> fields = commonFields(meeting);
        fields.put("scheduledStartAt", meeting.getScheduledStartAt());
        fields.put("inviteeIds", inviteeIds(meeting));
        fields.put("reason", meeting.getCancelReason());
        fields.put("cancelledBy", meeting.getCancelledBy());
        return fields;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    static String normalizeKey(String key) {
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

    static String displayName(InternalMember member) {
        String name = member == null || member.displayName() == null ? "" : member.displayName().strip();
        return name.length() <= DISPLAY_NAME_MAX ? name : name.substring(0, DISPLAY_NAME_MAX);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
