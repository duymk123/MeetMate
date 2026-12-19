package vn.meetmate.team.service.impl;

import org.springframework.stereotype.Service;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.client.MemberDirectory.Profile;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.dto.response.InternalMember;
import vn.meetmate.team.dto.response.MeetingDefaults;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
import vn.meetmate.team.dto.response.TeamSettings;
import vn.meetmate.team.entity.Team;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.repository.TeamRepository;
import vn.meetmate.team.repository.TeamRepository.MemberRow;
import vn.meetmate.team.repository.TeamSettingsQueries;
import vn.meetmate.team.service.InternalTeamService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tên hiển thị, email lấy từ auth-service qua MemberDirectory (timeout 2 giây kết nối, 5 giây đọc). Hồ sơ cache 60
 * giây: meeting-service gọi /members mỗi lần tạo hay sửa cuộc họp, tên đổi chậm một phút không ảnh hưởng nghiệp vụ.
 */
@Service
public class InternalTeamServiceImpl implements InternalTeamService {
    static final Duration PROFILE_TTL = Duration.ofSeconds(60);
    /** Quá số này thì bỏ các mục đã hết hạn để cache không lớn mãi. */
    private static final int CACHE_PRUNE_SIZE = 5_000;

    private record Cached(Profile profile, Instant expiresAt) {}

    private final TeamRepository teams;
    private final TeamSettingsQueries settings;
    private final MemberDirectory directory;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    public InternalTeamServiceImpl(TeamRepository teams, TeamSettingsQueries settings, MemberDirectory directory,
                                   Clock clock) {
        this.teams = teams;
        this.settings = settings;
        this.directory = directory;
        this.clock = clock;
    }

    @Override
    public List<InternalMember> members(UUID teamId) {
        requireTeam(teamId);
        List<MemberRow> rows = teams.allMembers(teamId.toString());
        Map<UUID, Profile> profiles = profiles(rows);
        return rows.stream().map(row -> toMember(teamId, row, profiles)).toList();
    }

    @Override
    public Optional<InternalMember> member(UUID teamId, UUID userId) {
        requireTeam(teamId);
        return teams.member(teamId.toString(), userId.toString())
                .map(row -> toMember(teamId, row, profiles(List.of(row))));
    }

    @Override
    public MeetingDefaults meetingDefaults(UUID teamId) {
        Team team = requireTeam(teamId);
        TeamSettings teamSettings = settings.teamSettings(teamId).orElseThrow(InternalTeamServiceImpl::notFound);
        TeamFocusPolicy policy = settings.focusPolicy(teamId).orElseThrow(InternalTeamServiceImpl::notFound);
        return new MeetingDefaults(teamId, team.getName(), team.getTimezone(), teamSettings.llmMode(),
                teamSettings.transcriptRetentionDays(), teamSettings.minutesRetentionDays(), policy);
    }

    private Team requireTeam(UUID teamId) {
        return teams.findById(teamId).orElseThrow(InternalTeamServiceImpl::notFound);
    }

    private static InternalMember toMember(UUID teamId, MemberRow row, Map<UUID, Profile> profiles) {
        UUID userId = UUID.fromString(row.getUserId());
        Profile profile = profiles.get(userId);
        return new InternalMember(teamId, userId, row.getRole(), profile.displayName(), profile.email(),
                row.getJoinedAt().toInstant());
    }

    /** Hồ sơ của mọi người trong rows; thiếu một người thì MemberDirectory báo SERVICE_UNAVAILABLE. */
    private Map<UUID, Profile> profiles(List<MemberRow> rows) {
        Instant now = clock.instant();
        Map<UUID, Profile> result = new HashMap<>();
        Set<UUID> missing = new HashSet<>();
        for (MemberRow row : rows) {
            UUID id = UUID.fromString(row.getUserId());
            Cached cached = cache.get(id);
            if (cached != null && cached.expiresAt().isAfter(now)) {
                result.put(id, cached.profile());
            } else {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            Map<UUID, Profile> fetched = directory.profiles(missing);
            if (cache.size() > CACHE_PRUNE_SIZE) {
                cache.values().removeIf(entry -> !entry.expiresAt().isAfter(now));
            }
            fetched.forEach((id, profile) -> cache.put(id, new Cached(profile, now.plus(PROFILE_TTL))));
            result.putAll(fetched);
        }
        return result;
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
    }
}
