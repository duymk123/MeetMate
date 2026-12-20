package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.AiClient;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesSource;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.dto.response.MinutesContentResponse;
import vn.meetmate.meeting.dto.response.MinutesVersionResponse;
import vn.meetmate.meeting.dto.response.MinutesVersionSummaryResponse;
import vn.meetmate.meeting.dto.response.MinutesViewResponse;
import vn.meetmate.meeting.dto.response.PersonRef;
import vn.meetmate.meeting.dto.response.ProcessingStateResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.Minutes;
import vn.meetmate.meeting.entity.MinutesVersion;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.messaging.KafkaTopics;
import vn.meetmate.meeting.messaging.OutboxWriter;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.repository.MinutesVersionRepository;
import vn.meetmate.meeting.service.MinutesService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Xem, sửa, mở lại biên bản và yêu cầu tạo lại tóm tắt (DUY-15, DUY-16, DUY-17). Biên bản do summary.generated
 * hoặc processing.failed INSUFFICIENT_CONTENT tạo ra (AiResultServiceImpl). Quyền xem theo V10: người được mời thấy
 * phiên bản mới nhất; thành viên nhóm khác chỉ thấy phiên bản đã phát hành, hỏi team-service để kiểm thành viên.
 */
@Service
public class MinutesServiceImpl implements MinutesService {
    /** V11: tối đa 5 lần tạo lại một cuộc họp, khớp CHECK (reprocess_count BETWEEN 0 AND 5). */
    static final int REPROCESS_LIMIT = 5;

    private final MeetingRepository meetings;
    private final MinutesRepository minutesRepository;
    private final MinutesVersionRepository versions;
    private final TeamClient teamClient;
    private final AiClient aiClient;
    private final OutboxWriter outbox;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate readTx;

    public MinutesServiceImpl(MeetingRepository meetings, MinutesRepository minutesRepository,
                              MinutesVersionRepository versions, TeamClient teamClient, AiClient aiClient,
                              OutboxWriter outbox, Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.minutesRepository = minutesRepository;
        this.versions = versions;
        this.teamClient = teamClient;
        this.aiClient = aiClient;
        this.outbox = outbox;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public MinutesViewResponse view(Actor actor, UUID meetingId) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            Optional<Minutes> minutes = minutesRepository.findByMeetingId(meetingId);
            Optional<MeetingParticipant> invited = invited(meeting, actor);
            if (invited.isEmpty()) {
                // Người không được mời chỉ xem bản đã phát hành, và phải là thành viên nhóm (BR-SUM-04).
                Minutes published = minutes.filter(m -> m.getPublishedVersionNumber() != null)
                        .orElseThrow(MinutesServiceImpl::notFound);
                teamClient.getMember(meeting.getTeamId(), actor.userId());
                requireNotPurged(published);
                return buildView(meeting, published, published.getPublishedVersionNumber(), false, false);
            }
            if (minutes.isEmpty()) {
                return emptyView(meeting);
            }
            requireNotPurged(minutes.get());
            return buildView(meeting, minutes.get(), minutes.get().getLatestVersionNumber(), true,
                    isHost(invited.get()));
        });
    }

    @Override
    public List<MinutesVersionSummaryResponse> versions(Actor actor, UUID meetingId) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireInvited(meeting, actor);
            Optional<Minutes> minutes = minutesRepository.findByMeetingId(meetingId);
            if (minutes.isEmpty()) return List.<MinutesVersionSummaryResponse>of();
            Map<UUID, String> names = names(meeting);
            Integer published = minutes.get().getPublishedVersionNumber();
            return versions.findByMinutesIdOrderByVersionNumberDesc(minutes.get().getId()).stream()
                    .map(v -> new MinutesVersionSummaryResponse(v.getVersionNumber(), v.getSource(),
                            creator(v, names), v.getCreatedAt(), isPublished(v, published)))
                    .toList();
        });
    }

    @Override
    public MinutesVersionResponse version(Actor actor, UUID meetingId, int versionNumber) {
        return readTx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireInvited(meeting, actor);
            Minutes minutes = minutesRepository.findByMeetingId(meetingId).orElseThrow(MinutesServiceImpl::notFound);
            MinutesVersion version = versions.findByMinutesIdAndVersionNumber(minutes.getId(), versionNumber)
                    .orElseThrow(MinutesServiceImpl::notFound);
            return toResponse(version, names(meeting), minutes.getPublishedVersionNumber());
        });
    }

    @Override
    public MinutesViewResponse save(Actor actor, UUID meetingId, Integer baseVersionNumber, MinutesContent content) {
        return tx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireHost(meeting, actor);
            Minutes minutes = minutesRepository.findByMeetingIdForUpdate(meetingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE, "Minutes are not available yet"));
            requireNotPurged(minutes);
            if (minutes.getStatus() != MinutesStatus.DRAFT) {
                throw minutesState(minutes.getStatus());
            }
            // Khóa lạc quan theo số phiên bản (UC-SUM-03 E2): null nghĩa là biên bản rỗng chưa có phiên bản nào.
            Integer latest = minutes.getLatestVersionNumber() == 0 ? null : minutes.getLatestVersionNumber();
            if (!Objects.equals(baseVersionNumber, latest)) {
                throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Minutes have a newer version");
            }
            int number = minutes.getLatestVersionNumber() + 1;
            versions.save(MinutesVersion.fromHost(minutes.getId(), number, content, actor.userId(), now()));
            minutes.setLatestVersionNumber(number);
            minutesRepository.saveAndFlush(minutes);
            return buildView(meeting, minutes, number, true, true);
        });
    }

    @Override
    public MinutesViewResponse publish(Actor actor, UUID meetingId, int versionNumber) {
        return tx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireHost(meeting, actor);
            Minutes minutes = minutesRepository.findByMeetingIdForUpdate(meetingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE, "Minutes are not available yet"));
            requireNotPurged(minutes);
            // UC-SUM-05 E2: đã PUBLISHED mà chưa mở lại thì không có gì để phát hành.
            if (minutes.getStatus() != MinutesStatus.DRAFT) {
                throw minutesState(minutes.getStatus());
            }
            if (minutes.getLatestVersionNumber() == 0) {
                throw new BusinessException(ErrorCode.MINUTES_EMPTY, "Minutes are empty");
            }
            if (versionNumber != minutes.getLatestVersionNumber()) {
                throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Minutes have a newer version");
            }
            MinutesVersion version = versions.findByMinutesIdAndVersionNumber(minutes.getId(), versionNumber)
                    .orElseThrow(() -> new IllegalStateException("Latest minutes version is missing"));
            if (isEmpty(version.getContent())) {
                throw new BusinessException(ErrorCode.MINUTES_EMPTY, "Minutes are empty");
            }
            boolean republished = minutes.getPublishedVersionNumber() != null;
            Instant now = now();
            minutes.setStatus(MinutesStatus.PUBLISHED);
            minutes.setPublishedVersionNumber(versionNumber);
            minutes.setPublishedAt(now);
            minutes.setPublishedBy(actor.userId());
            minutesRepository.saveAndFlush(minutes);
            outbox.append(KafkaTopics.MINUTES_PUBLISHED, meetingId, now,
                    publishedPayload(meeting, version, republished, actor.userId()));
            return buildView(meeting, minutes, versionNumber, true, true);
        });
    }

    @Override
    public MinutesViewResponse reopen(Actor actor, UUID meetingId) {
        return tx.execute(status -> {
            Meeting meeting = findMeeting(meetingId);
            MeetingRules.requireHost(meeting, actor);
            Minutes minutes = minutesRepository.findByMeetingIdForUpdate(meetingId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATE, "Minutes are not available yet"));
            requireNotPurged(minutes);
            if (minutes.getStatus() != MinutesStatus.PUBLISHED) {
                throw minutesState(minutes.getStatus());
            }
            // Giữ published_version_number: thành viên không được mời vẫn thấy bản đã phát hành (UC-SUM-03 A2).
            minutes.setStatus(MinutesStatus.DRAFT);
            minutesRepository.saveAndFlush(minutes);
            return buildView(meeting, minutes, minutes.getLatestVersionNumber(), true, true);
        });
    }

    @Override
    public ProcessingStateResponse regenerate(Actor actor, UUID meetingId, boolean reextractTasks) {
        return tx.execute(status -> {
            // Khóa cuộc họp tới khi ghi xong: hai lần bấm cùng lúc không gọi ai-service hai lần, không vượt V11.
            Meeting meeting = meetings.findByIdForUpdate(meetingId).orElseThrow(MinutesServiceImpl::notFound);
            MeetingRules.requireHost(meeting, actor);
            if (meeting.getStatus() != MeetingStatus.ENDED) {
                throw MeetingRules.invalidState(meeting.getStatus());
            }
            if (meeting.getReprocessCount() >= REPROCESS_LIMIT) {
                throw new BusinessException(ErrorCode.REPROCESS_LIMIT_REACHED, "Minutes were regenerated 5 times");
            }
            // Mục 9.2 SYSTEM-OVERVIEW: chỉ tạo lại từ COMPLETED hoặc FAILED. NOT_STARTED là job chưa được tạo.
            if (meeting.getProcessingStatus() != ProcessingStatus.COMPLETED
                    && meeting.getProcessingStatus() != ProcessingStatus.FAILED) {
                throw new BusinessException(ErrorCode.PROCESSING_IN_PROGRESS, "AI processing is in progress");
            }
            if (!transcriptAvailable(meeting)) {
                throw new BusinessException(ErrorCode.TRANSCRIPT_EXPIRED, "Transcript has expired");
            }
            AiClient.ProcessingJob job = aiClient.reprocess(meetingId, actor.userId(), reextractTasks);
            // Không đổi processing_sequence: sự kiện của job mới có sequence lớn hơn sẽ ghi đè bản này.
            meeting.setReprocessCount(meeting.getReprocessCount() + 1);
            meeting.setProcessingStatus(job.status());
            meeting.setProcessingFailureReason(null);
            meeting.setProcessingUpdatedAt(job.updatedAt());
            meetings.saveAndFlush(meeting);
            return ProcessingStateResponse.of(meeting);
        });
    }

    /** Dựng MinutesView với phiên bản số shownVersion (0 là chưa có phiên bản). */
    private MinutesViewResponse buildView(Meeting meeting, Minutes minutes, int shownVersion, boolean invited,
                                          boolean host) {
        Map<UUID, String> names = names(meeting);
        MinutesVersionResponse shown = shownVersion == 0 ? null
                : versions.findByMinutesIdAndVersionNumber(minutes.getId(), shownVersion)
                        .map(v -> toResponse(v, names, minutes.getPublishedVersionNumber()))
                        .orElse(null);
        Integer latest = invited && minutes.getLatestVersionNumber() > 0 ? minutes.getLatestVersionNumber() : null;
        PersonRef publishedBy = minutes.getPublishedBy() == null ? null
                : new PersonRef(minutes.getPublishedBy(), names.get(minutes.getPublishedBy()), null);
        return new MinutesViewResponse(meeting.getId(), minutes.getStatus(), shown, latest,
                minutes.getPublishedVersionNumber(), minutes.getPublishedAt(), publishedBy,
                host && minutes.getStatus() == MinutesStatus.DRAFT, regenerateRemaining(meeting),
                transcriptAvailable(meeting), ProcessingStateResponse.of(meeting));
    }

    /** Chưa có biên bản: job chưa xong, lỗi chưa tạo biên bản, hoặc cuộc họp chưa kết thúc (UC-SUM-02 A2, A3). */
    private MinutesViewResponse emptyView(Meeting meeting) {
        return new MinutesViewResponse(meeting.getId(), null, null, null, null, null, null, false,
                regenerateRemaining(meeting), transcriptAvailable(meeting), ProcessingStateResponse.of(meeting));
    }

    private static MinutesVersionResponse toResponse(MinutesVersion version, Map<UUID, String> names,
                                                     Integer publishedVersion) {
        // actionItemIds chờ task-service GET /internal/tasks (NEN-TASK-02); tạm trả rỗng.
        return new MinutesVersionResponse(version.getVersionNumber(), version.getSource(), creator(version, names),
                version.getCreatedAt(), isPublished(version, publishedVersion),
                MinutesContentResponse.of(version.getContent(), List.of()),
                version.getSource() == MinutesSource.AI);
    }

    /** UC-SUM-05 E3: mọi phần đều trống. */
    private static boolean isEmpty(MinutesContent content) {
        return content.overview().isBlank() && content.topics().isEmpty() && content.decisions().isEmpty()
                && content.openIssues().isEmpty();
    }

    /**
     * Payload minutes.published (docs/kafka/events.md). Email chỉ mang tóm tắt chung và nội dung quyết định, không có
     * bằng chứng (BR-NOTI-03).
     */
    private static Map<String, Object> publishedPayload(Meeting meeting, MinutesVersion version, boolean republished,
                                                        UUID publishedBy) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("meetingId", meeting.getId());
        fields.put("teamId", meeting.getTeamId());
        fields.put("teamName", meeting.getTeamName());
        fields.put("title", meeting.getTitle());
        fields.put("timezone", meeting.getTimezone());
        fields.put("startedAt", meeting.getStartedAt());
        fields.put("versionNumber", version.getVersionNumber());
        fields.put("republished", republished);
        fields.put("publishedBy", publishedBy);
        fields.put("overview", version.getContent().overview());
        fields.put("decisions", version.getContent().decisions().stream().map(MinutesContent.Item::text).toList());
        fields.put("aiGenerated", version.getSource() == MinutesSource.AI);
        return fields;
    }

    private static PersonRef creator(MinutesVersion version, Map<UUID, String> names) {
        return version.getCreatedBy() == null ? null
                : new PersonRef(version.getCreatedBy(), names.get(version.getCreatedBy()), null);
    }

    private static boolean isPublished(MinutesVersion version, Integer publishedVersion) {
        return publishedVersion != null && publishedVersion == version.getVersionNumber();
    }

    /** Tên đã chụp ở meeting_participants, gồm cả người đã REMOVED. */
    private static Map<UUID, String> names(Meeting meeting) {
        return meeting.getParticipants().stream().collect(java.util.stream.Collectors.toMap(
                MeetingParticipant::getUserId, MeetingParticipant::getDisplayName, (first, second) -> first));
    }

    private static Optional<MeetingParticipant> invited(Meeting meeting, Actor actor) {
        return MeetingRules.activeParticipants(meeting).stream()
                .filter(p -> p.getUserId().equals(actor.userId())).findFirst();
    }

    private static boolean isHost(MeetingParticipant participant) {
        return participant.getRole() == ParticipantRole.HOST;
    }

    private static int regenerateRemaining(Meeting meeting) {
        return Math.max(0, REPROCESS_LIMIT - meeting.getReprocessCount());
    }

    /** Phiên âm còn tới ended_at cộng transcript_retention_days (C13). */
    private boolean transcriptAvailable(Meeting meeting) {
        return meeting.getEndedAt() == null
                || meeting.getEndedAt().plus(Duration.ofDays(meeting.getTranscriptRetentionDays())).isAfter(now());
    }

    private static void requireNotPurged(Minutes minutes) {
        if (minutes.getPurgedAt() != null) {
            throw new BusinessException(ErrorCode.MINUTES_EXPIRED, "Minutes have expired");
        }
    }

    private static BusinessException minutesState(MinutesStatus current) {
        return new BusinessException(ErrorCode.INVALID_STATE, "Minutes are " + current,
                Map.of("currentStatus", current.name()));
    }

    private Meeting findMeeting(UUID meetingId) {
        return meetings.findById(meetingId).orElseThrow(MinutesServiceImpl::notFound);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found");
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
