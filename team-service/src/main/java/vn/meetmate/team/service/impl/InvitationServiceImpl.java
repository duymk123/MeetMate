package vn.meetmate.team.service.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.team.client.MemberDirectory;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.dto.response.*;
import vn.meetmate.team.entity.*;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.messaging.KafkaTopics;
import vn.meetmate.team.messaging.OutboxWriter;
import vn.meetmate.team.repository.*;
import vn.meetmate.team.service.InvitationService;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class InvitationServiceImpl implements InvitationService {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final SecureRandom random = new SecureRandom();
    private final TeamRepository teams;
    private final InvitationRepository invitations;
    private final InviteCodeRepository codes;
    private final MemberDirectory directory;
    private final OutboxWriter outbox;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int memberLimit;
    private final Duration lifetime;

    public InvitationServiceImpl(TeamRepository teams, InvitationRepository invitations, InviteCodeRepository codes,
            MemberDirectory directory, OutboxWriter outbox, PlatformTransactionManager manager, Clock clock,
            @Value("${meetmate.team.member-limit:50}") int memberLimit,
            @Value("${meetmate.team.invitation-days:7}") int invitationDays) {
        this.teams = teams;
        this.invitations = invitations;
        this.codes = codes;
        this.directory = directory;
        this.outbox = outbox;
        this.tx = new TransactionTemplate(manager);
        this.clock = clock;
        this.memberLimit = memberLimit;
        this.lifetime = Duration.ofDays(invitationDays);
    }

    @Override
    @Transactional
    public List<InvitationView> list(UUID team, UUID actor, InvitationStatus status) {
        lockAsManager(team, actor);
        invitations.expire(team, clock.instant());
        return invitations.list(team, status).stream().map(InvitationView::from).toList();
    }

    @Override
    public InviteBatchResult invite(UUID team, UUID actor, List<String> emails) {
        var profiles = loadProfiles(team, actor);
        return tx.execute(ignored -> {
            Team group = lockAsManager(team, actor);
            Set<String> members = currentEmails(team, profiles);
            Instant now = clock.instant();
            invitations.expire(team, now);
            Set<String> pending = invitations.pendingEmails(team);
            Set<String> seen = new HashSet<>();
            var results = new ArrayList<InviteBatchResult.Item>();
            for (String address : emails) {
                String email = address.strip().toLowerCase(Locale.ROOT);
                InviteBatchResult.Outcome outcome;
                InvitationView view = null;
                if (!seen.add(email)) {
                    outcome = InviteBatchResult.Outcome.DUPLICATE;
                } else if (members.contains(email)) {
                    outcome = InviteBatchResult.Outcome.ALREADY_MEMBER;
                } else if (pending.contains(email)) {
                    outcome = InviteBatchResult.Outcome.ALREADY_INVITED;
                } else {
                    ensureCapacity(profiles.size(), pending.size());
                    pending.add(email);
                    var row = invitations.saveAndFlush(new TeamInvitation(team, email, actor, now.plus(lifetime)));
                    publish(group, row, profiles.get(actor).displayName(), false, now);
                    outcome = InviteBatchResult.Outcome.INVITED;
                    view = InvitationView.from(row);
                }
                results.add(new InviteBatchResult.Item(email, outcome, view));
            }
            return new InviteBatchResult(results);
        });
    }

    @Override
    @Transactional
    public void revoke(UUID team, UUID actor, UUID invitation) {
        lockAsManager(team, actor);
        Instant now = clock.instant();
        TeamInvitation row = findInvitation(team, invitation);
        if (row.getStatus() != InvitationStatus.PENDING || !row.getExpiresAt().isAfter(now)) throw invalidState();
        row.revoke(now);
    }

    @Override
    public InvitationView resend(UUID team, UUID actor, UUID invitation) {
        var profiles = loadProfiles(team, actor);
        return tx.execute(ignored -> {
            Team group = lockAsManager(team, actor);
            Set<String> members = currentEmails(team, profiles);
            Instant now = clock.instant();
            invitations.expire(team, now);
            TeamInvitation row = findInvitation(team, invitation);
            if (members.contains(row.getEmail())) throw invalidState();
            if (row.getStatus() == InvitationStatus.EXPIRED) {
                Set<String> pending = invitations.pendingEmails(team);
                if (pending.contains(row.getEmail())) throw invalidState();
                ensureCapacity(profiles.size(), pending.size());
            } else if (row.getStatus() != InvitationStatus.PENDING) {
                throw invalidState();
            }
            row.renew(actor, now.plus(lifetime));
            publish(group, row, profiles.get(actor).displayName(), true, now);
            return InvitationView.from(row);
        });
    }

    @Override
    public InviteCode generateCode(UUID team, UUID actor) {
        // Mã duy nhất trên toàn hệ thống. Nếu đụng mã của nhóm khác, rollback cả lần thay mã và sinh lại.
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(ignored -> {
                    lockAsManager(team, actor);
                    Instant now = clock.instant();
                    StringBuilder code = new StringBuilder(8);
                    for (int i = 0; i < 8; i++) code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
                    var result = new InviteCode(code.toString(), now.plus(lifetime));
                    codes.replaceActive(team, now);
                    codes.insert(team, result.code(), actor, now, result.expiresAt());
                    return result;
                });
            } catch (DuplicateKeyException collision) {
                if (attempt == 3) throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Vui lòng thử tạo mã lại");
            }
        }
    }

    @Override
    @Transactional
    public void disableCode(UUID team, UUID actor) {
        lockAsManager(team, actor);
        codes.disableActive(team, clock.instant());
    }

    @Scheduled(fixedDelayString = "${meetmate.team.invitation-expiry-delay-ms:60000}",
               initialDelayString = "${meetmate.team.invitation-expiry-delay-ms:60000}")
    @Transactional
    public void expireInvitations() {
        invitations.expire(null, clock.instant());
    }

    private TeamInvitation findInvitation(UUID team, UUID id) {
        return invitations.findByIdAndTeamId(id, team).orElseThrow(() ->
                new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy lời mời"));
    }

    private void requireManager(UUID team, UUID actor) {
        var membership = teams.membership(actor.toString(), team.toString()).orElseThrow(() ->
                new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy nhóm"));
        if (!membership.role().managesTeam()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Chỉ trưởng nhóm, phó nhóm được quản lý lời mời");
        }
    }

    private Team lockAsManager(UUID team, UUID actor) {
        Team group = teams.lockById(team).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy nhóm"));
        requireManager(team, actor);
        return group;
    }

    private Set<UUID> memberIds(UUID team) {
        return teams.memberIds(team.toString()).stream().map(UUID::fromString).collect(Collectors.toSet());
    }

    private Map<UUID, MemberDirectory.Profile> loadProfiles(UUID team, UUID actor) {
        requireManager(team, actor);
        return directory.profiles(memberIds(team));
    }

    // Gọi auth trước khi khóa. Nếu danh sách đã đổi trong lúc gọi HTTP, yêu cầu được thử lại.
    private Set<String> currentEmails(UUID team, Map<UUID, MemberDirectory.Profile> profiles) {
        if (!memberIds(team).equals(profiles.keySet())) {
            throw new BusinessException(ErrorCode.CONCURRENT_UPDATE, "Danh sách thành viên vừa thay đổi");
        }
        return profiles.values().stream().map(p -> p.email().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    private void ensureCapacity(int memberCount, int pendingCount) {
        if (memberCount + pendingCount >= memberLimit) {
            throw new BusinessException(ErrorCode.TEAM_MEMBER_LIMIT_REACHED, "Đã đạt giới hạn thành viên của nhóm");
        }
    }

    private static BusinessException invalidState() {
        return new BusinessException(ErrorCode.INVALID_STATE, "Trạng thái lời mời hiện tại không cho phép thao tác này");
    }

    private void publish(Team group, TeamInvitation row, String senderName, boolean resend, Instant now) {
        outbox.append(KafkaTopics.TEAM_MEMBER_INVITED, group.getId(), now, Map.of(
                "teamId", group.getId(), "teamName", group.getName(), "invitationId", row.getId(),
                "email", row.getEmail(), "invitedBy", row.getInvitedBy(), "invitedByName", senderName,
                "expiresAt", row.getExpiresAt(), "resend", resend));
    }
}
