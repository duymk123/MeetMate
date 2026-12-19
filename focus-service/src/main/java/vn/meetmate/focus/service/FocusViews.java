package vn.meetmate.focus.service;

import org.springframework.stereotype.Component;
import vn.meetmate.focus.common.WarningStatus;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;
import vn.meetmate.focus.dto.response.ParticipantReportResponse;
import vn.meetmate.focus.dto.response.WarningResponse;
import vn.meetmate.focus.entity.FocusReport;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.entity.WarningDispute;
import vn.meetmate.focus.repository.AppCatalogQueries;
import vn.meetmate.focus.repository.FocusParticipantReportRepository;
import vn.meetmate.focus.repository.FocusWarningRepository;
import vn.meetmate.focus.repository.WarningDisputeRepository;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Dựng response dùng chung cho người bị cảnh báo và chủ trì. Không kiểm quyền: bên gọi đã kiểm. */
@Component
public class FocusViews {
    private final FocusWarningRepository warnings;
    private final WarningDisputeRepository disputes;
    private final FocusParticipantReportRepository participantReports;
    private final AppCatalogQueries catalog;

    public FocusViews(FocusWarningRepository warnings, WarningDisputeRepository disputes,
                      FocusParticipantReportRepository participantReports, AppCatalogQueries catalog) {
        this.warnings = warnings;
        this.disputes = disputes;
        this.participantReports = participantReports;
        this.catalog = catalog;
    }

    public WarningResponse warning(FocusWarning warning) {
        return warnings(List.of(warning)).getFirst();
    }

    /** Kèm giải trình và tên mục danh mục, giữ thứ tự đã cho. */
    public List<WarningResponse> warnings(List<FocusWarning> items) {
        Map<UUID, WarningDispute> byWarning = disputes.findAllById(items.stream().map(FocusWarning::getId).toList())
                .stream().collect(Collectors.toMap(WarningDispute::getWarningId, Function.identity()));
        Map<String, String> names = catalog.displayNames(items.stream().map(FocusWarning::getCatalogItemKey)
                .filter(Objects::nonNull).collect(Collectors.toSet()));
        return items.stream()
                .map(warning -> WarningResponse.from(warning, byWarning.get(warning.getId()),
                        warning.getCatalogItemKey() == null ? null : names.get(warning.getCatalogItemKey())))
                .toList();
    }

    /** @param report null khi chưa có báo cáo */
    public ParticipantFocusDetail detail(MeetingFocusPolicy policy, FocusReport report, UUID userId) {
        UUID meetingId = policy.getMeetingId();
        List<FocusWarning> items = warnings.findByMeetingIdAndUserIdOrderByStartedAtAscIdAsc(meetingId, userId);
        ParticipantReportResponse participant = report == null ? null
                : participantReports.findByMeetingIdAndUserId(meetingId, userId)
                        .map(row -> ParticipantReportResponse.from(row, pendingDisputes(items))).orElse(null);
        return new ParticipantFocusDetail(meetingId, policy.getMeetingTitle(), userId, participant,
                report == null ? null : report.getDisputeDeadline(), warnings(items));
    }

    public static long pendingDisputes(List<FocusWarning> items) {
        return items.stream().filter(warning -> warning.getStatus() == WarningStatus.DISPUTED).count();
    }
}
