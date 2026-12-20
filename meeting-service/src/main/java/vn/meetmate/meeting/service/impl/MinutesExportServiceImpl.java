package vn.meetmate.meeting.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.client.TaskClient;
import vn.meetmate.meeting.client.TeamClient;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MinutesSource;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.dto.MinutesContent;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.entity.Minutes;
import vn.meetmate.meeting.entity.MinutesVersion;
import vn.meetmate.meeting.exception.BusinessException;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.repository.MinutesVersionRepository;
import vn.meetmate.meeting.service.MinutesExportService;
import vn.meetmate.meeting.service.impl.export.ExportFormat;
import vn.meetmate.meeting.service.impl.export.MinutesDocument;
import vn.meetmate.meeting.service.impl.export.MinutesRenderer;

import java.io.IOException;
import java.text.Normalizer;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * UC-SUM-06. Chọn phiên bản theo đúng quyền của GET /minutes: người được mời xuất bản mới nhất hoặc phiên bản chỉ định
 * (kể cả nháp, A1), người không được mời chỉ xuất bản đã phát hành và phải là thành viên nhóm. Bảng công việc lấy từ
 * task-service lúc xuất, ngoài transaction. Phụ lục phiên âm (A2) chưa làm: ai-service chưa có API nội bộ trả phiên âm.
 */
@Service
public class MinutesExportServiceImpl implements MinutesExportService {
    private static final Logger log = LoggerFactory.getLogger(MinutesExportServiceImpl.class);
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final int SLUG_MAX = 60;

    private final MeetingRepository meetings;
    private final MinutesRepository minutesRepository;
    private final MinutesVersionRepository versions;
    private final TeamClient teamClient;
    private final TaskClient taskClient;
    private final MinutesRenderer renderer;
    private final TransactionTemplate readTx;

    public MinutesExportServiceImpl(MeetingRepository meetings, MinutesRepository minutesRepository,
                                    MinutesVersionRepository versions, TeamClient teamClient, TaskClient taskClient,
                                    MinutesRenderer renderer, PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.minutesRepository = minutesRepository;
        this.versions = versions;
        this.teamClient = teamClient;
        this.taskClient = taskClient;
        this.renderer = renderer;
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public ExportedFile export(Actor actor, UUID meetingId, ExportFormat format, Integer versionNumber,
                               boolean includeTranscript) {
        if (includeTranscript) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "includeTranscript: transcript appendix is not available yet");
        }
        MinutesDocument withoutTasks = readTx.execute(status -> document(actor, meetingId, versionNumber));
        List<MinutesDocument.TaskRow> tasks = taskClient.meetingTasks(meetingId).stream()
                .map(task -> new MinutesDocument.TaskRow(task.title(),
                        task.assignee() == null ? null : task.assignee().displayName(), task.dueAt(), task.status()))
                .toList();
        MinutesDocument doc = withTasks(withoutTasks, tasks);
        byte[] body;
        try {
            body = renderer.render(doc, format);
        } catch (IOException | RuntimeException | LinkageError error) {
            // Không log nội dung biên bản (P13).
            log.error("Cannot export minutes of meeting {} as {}: {}", meetingId, format.extension(),
                    error.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.EXPORT_FAILED, "Cannot build export file");
        }
        return new ExportedFile(fileName(doc, format), format.contentType(), body);
    }

    private MinutesDocument document(Actor actor, UUID meetingId, Integer requested) {
        Meeting meeting = meetings.findById(meetingId).orElseThrow(MinutesExportServiceImpl::notFound);
        Minutes minutes = minutesRepository.findByMeetingId(meetingId).orElseThrow(MinutesExportServiceImpl::notFound);
        if (minutes.getPurgedAt() != null) {
            throw notFound();
        }
        Integer published = minutes.getPublishedVersionNumber();
        boolean invited = MeetingRules.activeParticipants(meeting).stream()
                .anyMatch(p -> p.getUserId().equals(actor.userId()));
        int number;
        if (invited) {
            number = requested != null ? requested : minutes.getLatestVersionNumber();
        } else {
            // BR-SUM-04: người không được mời chỉ thấy bản đã phát hành, và phải là thành viên nhóm.
            if (published == null || (requested != null && !requested.equals(published))) {
                throw notFound();
            }
            teamClient.getMember(meeting.getTeamId(), actor.userId());
            number = published;
        }
        MinutesVersion version = versions.findByMinutesIdAndVersionNumber(minutes.getId(), number)
                .orElseThrow(MinutesExportServiceImpl::notFound);

        Map<UUID, String> names = meeting.getParticipants().stream().collect(Collectors.toMap(
                MeetingParticipant::getUserId, MeetingParticipant::getDisplayName, (first, second) -> first));
        List<MeetingParticipant> people = MeetingRules.activeParticipants(meeting).stream()
                .sorted(MeetingDetailResponse.INVITEE_ORDER).toList();
        String host = people.stream().filter(p -> p.getRole() == ParticipantRole.HOST)
                .map(MeetingParticipant::getDisplayName).findFirst()
                .orElse(names.getOrDefault(meeting.getHostId(), ""));
        MinutesContent content = version.getContent();
        List<MinutesDocument.OpenIssue> issues = content.openIssues().stream()
                .map(issue -> new MinutesDocument.OpenIssue(issue.text(), Optional.ofNullable(issue.mentionedUserIds())
                        .orElse(List.of()).stream().map(names::get).filter(Objects::nonNull).toList()))
                .toList();
        return new MinutesDocument(meeting.getTitle(), meeting.getTeamName(), ZoneId.of(meeting.getTimezone()),
                meeting.getStartedAt(), meeting.getEndedAt(), host,
                people.stream().map(MeetingParticipant::getDisplayName).toList(),
                meeting.getAgenda().stream().map(item -> item.getTitle()).toList(),
                !Objects.equals(published, version.getVersionNumber()), version.getSource() == MinutesSource.AI,
                content, issues, List.of());
    }

    private static MinutesDocument withTasks(MinutesDocument doc, List<MinutesDocument.TaskRow> tasks) {
        return new MinutesDocument(doc.title(), doc.teamName(), doc.zone(), doc.startedAt(), doc.endedAt(),
                doc.hostName(), doc.participants(), doc.agenda(), doc.draft(), doc.aiGenerated(), doc.content(),
                doc.openIssues(), tasks);
    }

    /** `2026-12-13-hop-sprint.docx`: ngày theo múi giờ nhóm, tiêu đề bỏ dấu tiếng Việt. */
    static String fileName(MinutesDocument doc, ExportFormat format) {
        String date = doc.startedAt() == null ? "" : FILE_DATE.format(doc.startedAt().atZone(doc.zone())) + "-";
        String slug = Normalizer.normalize(doc.title().replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+)|(-+$)", "");
        if (slug.length() > SLUG_MAX) {
            slug = slug.substring(0, SLUG_MAX).replaceAll("-+$", "");
        }
        return date + (slug.isEmpty() ? "bien-ban" : slug) + "." + format.extension();
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Minutes not found");
    }
}
