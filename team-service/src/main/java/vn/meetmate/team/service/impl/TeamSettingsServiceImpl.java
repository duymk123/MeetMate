package vn.meetmate.team.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.team.client.FocusCatalog;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.dto.request.UpdateTeamFocusPolicyRequest;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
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

    private final TeamRepository teams;
    private final TeamSettingsQueries settings;
    private final FocusCatalog catalog;
    private final TransactionTemplate transaction;
    private final TransactionTemplate readOnly;
    private final Clock clock;

    public TeamSettingsServiceImpl(TeamRepository teams, TeamSettingsQueries settings, FocusCatalog catalog,
                                   PlatformTransactionManager manager, Clock clock) {
        this.teams = teams;
        this.settings = settings;
        this.catalog = catalog;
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
        requireOwner(role(teamId, actor));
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
            requireOwner(role(teamId, actor));
            Instant now = clock.instant();
            if (settings.updateFocusPolicy(teamId, request.focusEnabledByDefault(), request.cameraAllowed(),
                    request.defaultLevel().name(), actor, now, request.version()) != 1) {
                throw concurrentUpdate();
            }
            settings.replaceAppExceptions(teamId, keys, now);
            return settings.focusPolicy(teamId).orElseThrow();
        });
    }

    private String role(UUID teamId, UUID user) {
        return teams.membership(user.toString(), teamId.toString())
                .orElseThrow(TeamSettingsServiceImpl::groupNotFound).getMyRole();
    }

    private static void requireOwner(String role) {
        if (!"OWNER".equals(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Chỉ trưởng nhóm được đổi cài đặt nhóm");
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
