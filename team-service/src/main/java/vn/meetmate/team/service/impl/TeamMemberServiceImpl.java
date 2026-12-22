package vn.meetmate.team.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.common.TeamRole;
import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.dto.response.TeamMember;
import vn.meetmate.team.entity.Team;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.KafkaTopics;
import vn.meetmate.team.messaging.OutboxWriter;
import vn.meetmate.team.repository.TeamRepository;
import vn.meetmate.team.service.TeamMemberService;
import vn.meetmate.team.service.TeamService;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class TeamMemberServiceImpl implements TeamMemberService {
    private final TeamRepository teams;
    private final TeamService details;
    private final MemberDirectory directory;
    private final OutboxWriter outbox;
    private final Clock clock;

    public TeamMemberServiceImpl(TeamRepository teams, TeamService details, MemberDirectory directory,
                                 OutboxWriter outbox, Clock clock) {
        this.teams = teams;
        this.details = details;
        this.directory = directory;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Override
    public List<TeamMember> list(UUID teamId, UUID viewer) {
        var rows = teams.visibleMembers(teamId.toString(), viewer.toString());
        if (rows.isEmpty()) throw groupNotFound();
        var ids = rows.stream().map(row -> UUID.fromString(row.getUserId())).collect(Collectors.toSet());
        var profiles = directory.profiles(ids);
        // Quyền có thể bị thu hồi trong lúc gọi auth-service.
        if (teams.membership(viewer.toString(), teamId.toString()).isEmpty()) throw groupNotFound();
        return rows.stream().map(row -> {
            var profile = profiles.get(UUID.fromString(row.getUserId()));
            return new TeamMember(profile.userId(), profile.displayName(), profile.fullName(), profile.avatarUrl(),
                    row.getRole(), row.getJoinedAt().toInstant());
        }).toList();
    }

    @Override
    @Transactional
    public void remove(UUID teamId, UUID actor, UUID target) {
        Team team = lockTeam(teamId);
        TeamRole role = roleOf(teamId, actor);
        if (!role.managesTeam()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Chỉ trưởng nhóm, phó nhóm được xóa thành viên");
        }
        if (actor.equals(target)) {
            throw new BusinessException(ErrorCode.CANNOT_REMOVE_SELF, role == TeamRole.OWNER
                    ? "Hãy chuyển quyền trưởng nhóm trước khi rời nhóm" : "Hãy dùng Rời nhóm để tự rời");
        }
        // BR-TEAM-07: phó nhóm không xóa được trưởng nhóm và phó nhóm khác.
        if (role != TeamRole.OWNER && teams.membership(target.toString(), teamId.toString())
                .filter(membership -> membership.role().managesTeam()).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Phó nhóm chỉ xóa được thư ký và thành viên");
        }
        if (teams.removeMember(teamId.toString(), target.toString()) != 1) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy thành viên trong nhóm");
        }
        outbox.append(KafkaTopics.TEAM_MEMBER_REMOVED, teamId, clock.instant(), Map.of(
                "teamId", teamId, "teamName", team.getName(), "userId", target,
                "reason", "REMOVED_BY_OWNER", "removedBy", actor, "ownerId", team.getOwnerId()));
    }

    /**
     * UC-TEAM-05: khóa dòng teams như khi xóa hay chuyển quyền, nên vai trò không đổi giữa lúc kiểm và lúc xóa.
     * Người ngoài nhóm nhận 404 như mọi tài nguyên của nhóm.
     */
    @Override
    @Transactional
    public void leave(UUID teamId, UUID actor) {
        Team team = lockTeam(teamId);
        if (roleOf(teamId, actor) == TeamRole.OWNER) {
            throw new BusinessException(ErrorCode.OWNER_CANNOT_LEAVE, "Hãy chuyển quyền trưởng nhóm trước khi rời nhóm");
        }
        if (teams.removeMember(teamId.toString(), actor.toString()) != 1) throw groupNotFound();
        outbox.append(KafkaTopics.TEAM_MEMBER_REMOVED, teamId, clock.instant(), Map.of(
                "teamId", teamId, "teamName", team.getName(), "userId", actor,
                "reason", "LEFT", "removedBy", actor, "ownerId", team.getOwnerId()));
    }

    /** Khóa dòng teams như khi chuyển quyền, nên người gọi còn là trưởng nhóm tới lúc ghi. Gán lại vai trò cũ không lỗi. */
    @Override
    @Transactional
    public void changeRole(UUID teamId, UUID actor, UUID target, TeamRole role) {
        lockAsOwner(teamId, actor);
        if (role == TeamRole.OWNER) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Dùng chuyển quyền để đổi trưởng nhóm");
        }
        if (actor.equals(target)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Trưởng nhóm không tự đổi vai trò của mình");
        }
        if (teams.changeMemberRole(teamId.toString(), target.toString(), role.name()) != 1) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy thành viên trong nhóm");
        }
    }

    @Override
    @Transactional
    public TeamDetail transfer(UUID teamId, UUID actor, UUID target) {
        Team team = lockAsOwner(teamId, actor);
        if (actor.equals(target)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Chọn một thành viên khác để chuyển quyền");
        }
        // Hạ OWNER cũ trước để giữ khóa duy nhất owner_slot. Nếu bước sau sai, cả giao dịch hoàn tác.
        String id = teamId.toString();
        if (teams.demoteOwner(id, actor.toString()) != 1) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Quyền trưởng nhóm vừa thay đổi");
        }
        if (teams.changeMemberRole(id, target.toString(), TeamRole.OWNER.name()) != 1) {
            throw new BusinessException(ErrorCode.NOT_A_TEAM_MEMBER, "Người được chọn không phải thành viên nhóm");
        }
        team.transferOwnership(target);
        teams.flush();
        return details.detail(actor, teamId);
    }

    private Team lockAsOwner(UUID teamId, UUID actor) {
        Team team = lockTeam(teamId);
        if (roleOf(teamId, actor) != TeamRole.OWNER) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Chỉ trưởng nhóm được đổi vai trò");
        }
        return team;
    }

    private Team lockTeam(UUID teamId) {
        return teams.lockById(teamId).orElseThrow(TeamMemberServiceImpl::groupNotFound);
    }

    private TeamRole roleOf(UUID teamId, UUID user) {
        return teams.membership(user.toString(), teamId.toString())
                .orElseThrow(TeamMemberServiceImpl::groupNotFound).role();
    }

    private static BusinessException groupNotFound() {
        return new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
    }
}
