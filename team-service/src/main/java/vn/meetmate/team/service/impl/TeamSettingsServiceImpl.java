package vn.meetmate.team.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.team.client.AiLlmModes;
import vn.meetmate.team.client.FocusCatalog;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.common.TeamRole;
import vn.meetmate.team.dto.request.UpdateTeamFocusPolicyRequest;
import vn.meetmate.team.dto.request.UpdateTeamSettingsRequest;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
import vn.meetmate.team.dto.response.TeamSettings;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.repository.TeamRepository;
import vn.meetmate.team.repository.TeamSettingsQueries;
import vn.meetmate.team.service.TeamSettingsService;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class TeamSettingsServiceImpl implements TeamSettingsService {
    /** itemKey của CatalogItem (focus-service-openapi.yaml). Khóa sai dạng chắc chắn không có trong danh mục. */
    private static final Pattern ITEM_KEY = Pattern.compile("^[a-z0-9-]{2,50}$");
    /** Thời gian lưu cho phép (C13), khớp CHECK của team_settings. */
    private static final Set<Integer> TRANSCRIPT_RETENTION_DAYS = Set.of(30, 90, 180, 365);
    private static final Set<Integer> MINUTES_RETENTION_DAYS = Set.of(180, 365);

    private final TeamRepository teams;
    private final TeamSettingsQueries settings;
    private final FocusCatalog catalog;
    private final AiLlmModes llmModes;
    private final TransactionTemplate transaction;
    private final TransactionTemplate readOnly;
    private final Clock clock;

    public TeamSettingsServiceImpl(TeamRepository teams, TeamSettingsQueries settings, FocusCatalog catalog,
                                   AiLlmModes llmModes, PlatformTransactionManager manager, Clock clock) {
        this.teams = teams;
        this.settings = settings;
        this.catalog = catalog;
        this.llmModes = llmModes;
        this.transaction = new TransactionTemplate(manager);
        this.readOnly = new TransactionTemplate(manager);
        this.readOnly.setReadOnly(true);
        this.clock = clock;
    }

    @Override
    public TeamFocusPolicy focusPolicy(UUID teamId, UUID viewer) {
        return readOnly.execute(status -> {
            role(teamId, viewer);
            return settings.focusPolicy(teamId).orElseThrow(TeamSettingsServiceImpl::groupNotFound);
        });
    }

    /**
     * Kiểm quyền và version trước, gọi focus-service ngoài transaction để không giữ khóa trong lúc chờ mạng, rồi ghi
     * trong transaction có khóa dòng teams (cùng khóa với chuyển quyền) và kiểm lại version.
     */
    @Override
    public TeamFocusPolicy updateFocusPolicy(UUID teamId, UUID actor, UpdateTeamFocusPolicyRequest request) {
        requireManager(role(teamId, actor));
        TeamFocusPolicy current = settings.focusPolicy(teamId).orElseThrow(TeamSettingsServiceImpl::groupNotFound);
        requireVersion(current.version(), request.version());
        Set<String> keys = new LinkedHashSet<>(request.appExceptions());
        List<String> unknown = keys.stream().filter(key -> !ITEM_KEY.matcher(key).matches()).toList();
        if (unknown.isEmpty() && !keys.isEmpty()) unknown = catalog.missing(keys);
        if (!unknown.isEmpty()) {
            throw new BusinessException(ErrorCode.UNKNOWN_APP_CATEGORY,
                    "Mục ngoại lệ không có trong danh mục ứng dụng: " + String.join(", ", unknown));
        }
        return transaction.execute(status -> {
            teams.lockById(teamId).orElseThrow(TeamSettingsServiceImpl::groupNotFound);
            requireManager(role(teamId, actor));
            Instant now = clock.instant();
            if (settings.updateFocusPolicy(teamId, request.focusEnabledByDefault(), request.cameraAllowed(),
                    request.defaultLevel().name(), actor, now, request.version()) != 1) {
                throw concurrentUpdate();
            }
            settings.replaceAppExceptions(teamId, keys, now);
            return settings.focusPolicy(teamId).orElseThrow();
        });
    }

    @Override
    public TeamSettings settings(UUID teamId, UUID viewer) {
        return readOnly.execute(status -> {
            role(teamId, viewer);
            return settings.teamSettings(teamId).orElseThrow(TeamSettingsServiceImpl::groupNotFound);
        });
    }

    /**
     * Cùng thứ tự với updateFocusPolicy. Chỉ hỏi ai-service khi đổi chế độ LLM: giữ chế độ đang dùng thì vẫn lưu được
     * thời gian lưu dù admin vừa tắt chế độ đó.
     */
    @Override
    public TeamSettings updateSettings(UUID teamId, UUID actor, UpdateTeamSettingsRequest request) {
        if (!TRANSCRIPT_RETENTION_DAYS.contains(request.transcriptRetentionDays())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "transcriptRetentionDays phải là 30, 90, 180 hoặc 365");
        }
        if (request.minutesRetentionDays() != null && !MINUTES_RETENTION_DAYS.contains(request.minutesRetentionDays())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "minutesRetentionDays phải là 180, 365 hoặc null");
        }
        requireManager(role(teamId, actor));
        TeamSettings current = settings.teamSettings(teamId).orElseThrow(TeamSettingsServiceImpl::groupNotFound);
        requireVersion(current.version(), request.version());
        String mode = request.llmMode().name();
        if (!mode.equals(current.llmMode()) && !llmModes.enabled(request.llmMode())) {
            throw new BusinessException(ErrorCode.LLM_MODE_UNAVAILABLE, "Chế độ LLM này chưa được quản trị viên bật");
        }
        return transaction.execute(status -> {
            teams.lockById(teamId).orElseThrow(TeamSettingsServiceImpl::groupNotFound);
            requireManager(role(teamId, actor));
            if (settings.updateTeamSettings(teamId, mode, request.transcriptRetentionDays(),
                    request.minutesRetentionDays(), actor, clock.instant(), request.version()) != 1) {
                throw concurrentUpdate();
            }
            return settings.teamSettings(teamId).orElseThrow();
        });
    }

    private TeamRole role(UUID teamId, UUID user) {
        return teams.membership(user.toString(), teamId.toString())
                .orElseThrow(TeamSettingsServiceImpl::groupNotFound).role();
    }

    private static void requireManager(TeamRole role) {
        if (!role.managesTeam()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Chỉ trưởng nhóm, phó nhóm được đổi cài đặt nhóm");
        }
    }

    private static void requireVersion(long current, long requested) {
        if (current != requested) throw concurrentUpdate();
    }

    private static BusinessException concurrentUpdate() {
        return new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Cài đặt nhóm vừa được thay đổi");
    }

    private static BusinessException groupNotFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
    }
}
