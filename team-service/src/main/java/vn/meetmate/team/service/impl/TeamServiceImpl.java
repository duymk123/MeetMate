package vn.meetmate.team.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.dto.response.*;
import vn.meetmate.team.entity.Team;
import vn.meetmate.team.exception.BusinessException;
import vn.meetmate.team.repository.TeamRepository;
import vn.meetmate.team.service.TeamService;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneId;
import java.util.*;

@Service
public class TeamServiceImpl implements TeamService {
    private final TeamRepository teams;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final int memberLimit;

    public TeamServiceImpl(TeamRepository teams, PlatformTransactionManager manager, ObjectMapper json,
                           @Value("${meetmate.team.member-limit:50}") int memberLimit) {
        this.teams = teams;
        this.transaction = new TransactionTemplate(manager);
        this.json = json;
        this.memberLimit = memberLimit;
    }

    @Override
    public CreateResult create(UUID user, UUID idempotencyKey, CreateTeamRequest request) {
        String timezone = request.timezone() == null ? "Asia/Ho_Chi_Minh" : request.timezone();
        if (!ZoneId.getAvailableZoneIds().contains(timezone)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Múi giờ IANA không hợp lệ");
        }
        String key = idempotencyKey == null ? null : idempotencyKey.toString();
        String hash = key == null ? null : hash(request);
        try {
            return transaction.execute(status -> {
                if (key != null) {
                    var existing = replay(user, key, hash);
                    if (existing.isPresent()) return existing.get();
                }
                Team team = teams.saveAndFlush(new Team(request.name(), request.description(), timezone, user, key, hash));
                String id = team.getId().toString();
                teams.addCreator(UUID.randomUUID().toString(), id, user.toString());
                teams.createSettings(id, user.toString());
                teams.createFocusPolicy(id, user.toString());
                return new CreateResult(toDetail(team, "OWNER", 1), true);
            });
        } catch (DataIntegrityViolationException conflict) {
            // Hai request đồng thời: đọc kết quả đã commit bằng transaction mới sau rollback.
            if (key == null) throw conflict;
            return transaction.execute(status -> replay(user, key, hash).orElseThrow(() -> conflict));
        }
    }

    private String hash(CreateTeamRequest request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(request)));
        } catch (JsonProcessingException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Không thể tính hash cho yêu cầu tạo nhóm", error);
        }
    }

    private Optional<CreateResult> replay(UUID user, String key, String hash) {
        return teams.findByCreatedByAndIdempotencyKey(user, key).map(team -> {
            if (!hash.equals(team.getRequestHash())) {
                throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED, "Khóa đã dùng cho yêu cầu khác");
            }
            return new CreateResult(detail(user, team.getId()), false);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public List<TeamSummary> list(UUID user) {
        return teams.listForUser(user.toString()).stream()
                .map(row -> new TeamSummary(UUID.fromString(row.getTeamId()), row.getName(),
                        row.getMyRole(), row.getMemberCount())).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public TeamDetail detail(UUID user, UUID teamId) {
        var membership = teams.membership(user.toString(), teamId.toString())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy nhóm"));
        return toDetail(teams.findById(teamId).orElseThrow(), membership.getMyRole(), membership.getMemberCount());
    }

    private TeamDetail toDetail(Team team, String role, int count) {
        return new TeamDetail(team.getId(), team.getName(), team.getDescription(), team.getTimezone(),
                team.getOwnerId(), role, count, memberLimit, team.getCreatedAt(), team.getVersion());
    }
}
