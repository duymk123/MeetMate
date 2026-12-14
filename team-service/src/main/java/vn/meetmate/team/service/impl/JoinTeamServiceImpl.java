package vn.meetmate.team.service.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.*;
import vn.meetmate.team.dto.response.*;
import vn.meetmate.team.entity.*;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.*;
import vn.meetmate.team.repository.*;
import vn.meetmate.team.service.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class JoinTeamServiceImpl implements JoinTeamService {
    private final TeamRepository teams;
    private final InvitationRepository invitations;
    private final InviteCodeRepository codes;
    private final InviteCodeAttempts attempts;
    private final MemberDirectory directory;
    private final OutboxWriter outbox;
    private final TeamService teamService;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final int memberLimit;

    public JoinTeamServiceImpl(TeamRepository teams, InvitationRepository invitations, InviteCodeRepository codes,
            InviteCodeAttempts attempts, MemberDirectory directory, OutboxWriter outbox, TeamService teamService,
            Clock clock, PlatformTransactionManager manager, @Value("${meetmate.team.member-limit:50}") int memberLimit) {
        this.teams = teams;
        this.invitations = invitations;
        this.codes = codes;
        this.attempts = attempts;
        this.directory = directory;
        this.outbox = outbox;
        this.teamService = teamService;
        this.clock = clock;
        this.tx = new TransactionTemplate(manager);
        this.memberLimit = memberLimit;
    }

    @Override
    public List<IncomingInvitation> incoming(Actor actor) {
        if (actor.email() == null) return List.of();
        String email = actor.email().toLowerCase(Locale.ROOT);
        // Collation của MySQL có thể bỏ dấu; kiểm lại đúng địa chỉ trước khi trả dữ liệu.
        var rows = invitations.incoming(email, clock.instant()).stream().filter(i -> email.equals(i.getEmail())).toList();
        var senders = rows.stream().map(InvitationRepository.IncomingRow::getInvitedBy).distinct().toList();
        Map<UUID, MemberDirectory.Profile> profiles = new HashMap<>();
        for (int start = 0; start < senders.size(); start += 200) {
            profiles.putAll(directory.profiles(Set.copyOf(senders.subList(start, Math.min(start + 200, senders.size())))));
        }
        return rows.stream().map(i -> new IncomingInvitation(i.getInvitationId(), i.getTeamId(), i.getTeamName(),
                profiles.get(i.getInvitedBy()).displayName(), i.getExpiresAt())).toList();
    }

    @Override
    public TeamDetail accept(Actor actor, UUID invitationId) {
        TeamInvitation candidate = addressedTo(actor, invitationId);
        checkAcceptable(candidate, actor);
        checkCanJoin(candidate.getTeamId(), actor.userId());
        String name = displayName(actor);
        return tx.execute(status -> {
            Team team = lockTeam(candidate.getTeamId());
            TeamInvitation invitation = addressedTo(actor, invitationId);
            checkAcceptable(invitation, actor);
            return addMember(team, actor, name, invitation);
        });
    }

    @Override
    public void decline(Actor actor, UUID invitationId) {
        UUID teamId = addressedTo(actor, invitationId).getTeamId();
        tx.executeWithoutResult(status -> {
            lockTeam(teamId);
            TeamInvitation row = addressedTo(actor, invitationId);
            if (row.getStatus() == InvitationStatus.DECLINED) return;
            requirePending(row);
            row.decline(clock.instant());
        });
    }

    @Override
    public TeamDetail joinByCode(Actor actor, String code) {
        attempts.check(actor.userId());
        UUID teamId = activeCode(actor, code).teamId();
        checkCanJoin(teamId, actor.userId());
        String name = displayName(actor);
        return tx.execute(status -> {
            Team team = lockTeam(teamId);
            activeCode(actor, code);
            return addMember(team, actor, name, null);
        });
    }

    private InviteCodeRepository.CodeRow activeCode(Actor actor, String code) {
        var row = codes.find(code);
        if (row.isEmpty()) {
            attempts.failed(actor.userId());
            throw notFound();
        }
        if (!"ACTIVE".equals(row.get().status()) || !row.get().expiresAt().isAfter(clock.instant())) {
            attempts.failed(actor.userId());
            throw expired();
        }
        return row.get();
    }

    private TeamInvitation addressedTo(Actor actor, UUID id) {
        if (actor.email() == null) throw notFound();
        return invitations.findById(id).filter(i -> i.getEmail().equals(actor.email().toLowerCase(Locale.ROOT)))
                .orElseThrow(JoinTeamServiceImpl::notFound);
    }

    private void checkAcceptable(TeamInvitation row, Actor actor) {
        if (row.getStatus() == InvitationStatus.ACCEPTED && teams.membership(actor.userId().toString(),
                row.getTeamId().toString()).isPresent()) throw alreadyMember();
        requirePending(row);
    }

    private void requirePending(TeamInvitation row) {
        if (row.getStatus() != InvitationStatus.PENDING || !row.getExpiresAt().isAfter(clock.instant())) throw expired();
    }

    private Team lockTeam(UUID id) {
        return teams.lockById(id).orElseThrow(JoinTeamServiceImpl::notFound);
    }

    private String displayName(Actor actor) {
        return directory.profiles(Set.of(actor.userId())).get(actor.userId()).displayName();
    }

    private void checkCanJoin(UUID team, UUID user) {
        if (teams.membership(user.toString(), team.toString()).isPresent()) throw alreadyMember();
        if (teams.memberCount(team.toString()) >= memberLimit)
            throw new BusinessException(ErrorCode.TEAM_MEMBER_LIMIT_REACHED, "Nhóm đã đủ thành viên");
    }

    private TeamDetail addMember(Team team, Actor actor, String name, TeamInvitation invitation) {
        checkCanJoin(team.getId(), actor.userId());
        Instant now = clock.instant();
        String via = invitation == null ? "INVITE_CODE" : "INVITATION";
        UUID id = invitation == null ? null : invitation.getId();
        if (invitation != null) {
            invitation.accept(actor.userId(), now);
        } else if (actor.email() != null) {
            // Vào bằng mã cũng hoàn tất lời mời đang chờ của chính email đã xác minh.
            String email = actor.email().toLowerCase(Locale.ROOT);
            invitations.findByTeamIdAndEmailAndStatusAndExpiresAtAfter(team.getId(), email, InvitationStatus.PENDING, now)
                    .filter(row -> email.equals(row.getEmail())).ifPresent(row -> row.accept(actor.userId(), now));
        }
        teams.addMember(UUID.randomUUID().toString(), team.getId().toString(), actor.userId().toString(),
                via, id == null ? null : id.toString(), now);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("teamId", team.getId());
        event.put("teamName", team.getName());
        event.put("userId", actor.userId());
        event.put("displayName", name);
        event.put("joinedVia", via);
        event.put("invitationId", id);
        event.put("ownerId", team.getOwnerId());
        outbox.append(KafkaTopics.TEAM_MEMBER_JOINED, team.getId(), now, event);
        return teamService.detail(actor.userId(), team.getId());
    }

    private static BusinessException alreadyMember() {
        return new BusinessException(ErrorCode.ALREADY_TEAM_MEMBER, "Bạn đã là thành viên của nhóm");
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.INVITATION_NOT_FOUND, "Không tìm thấy lời mời");
    }

    private static BusinessException expired() {
        return new BusinessException(ErrorCode.INVITATION_EXPIRED, "Lời mời đã hết hiệu lực");
    }
}
