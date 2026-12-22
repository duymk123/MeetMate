package vn.meetmate.team.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import vn.meetmate.team.common.TeamRole;
import vn.meetmate.team.entity.Team;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TeamRepository extends JpaRepository<Team, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Team t where t.id = :teamId")
    Optional<Team> lockById(UUID teamId);

    @Query(value = "SELECT user_id FROM team_members WHERE team_id = :teamId", nativeQuery = true)
    List<String> memberIds(String teamId);

    interface MemberRow {
        String getUserId();
        String getRole();
        java.sql.Timestamp getJoinedAt();
    }

    @Query(value = """
            SELECT m.user_id AS userId, m.role AS role, m.joined_at AS joinedAt
            FROM team_members m WHERE m.team_id = :teamId
              AND EXISTS (SELECT 1 FROM team_members viewer
                          WHERE viewer.team_id = m.team_id AND viewer.user_id = :viewerId)
            ORDER BY CASE m.role WHEN 'OWNER' THEN 0 WHEN 'DEPUTY' THEN 1 WHEN 'SECRETARY' THEN 2 ELSE 3 END,
                     m.joined_at, m.user_id
            """, nativeQuery = true)
    List<MemberRow> visibleMembers(String teamId, String viewerId);

    /** Mọi thành viên cho REST nội bộ (NEN-TEAM-01), cùng thứ tự với visibleMembers. */
    @Query(value = """
            SELECT m.user_id AS userId, m.role AS role, m.joined_at AS joinedAt
            FROM team_members m WHERE m.team_id = :teamId
            ORDER BY CASE m.role WHEN 'OWNER' THEN 0 WHEN 'DEPUTY' THEN 1 WHEN 'SECRETARY' THEN 2 ELSE 3 END,
                     m.joined_at, m.user_id
            """, nativeQuery = true)
    List<MemberRow> allMembers(String teamId);

    @Query(value = """
            SELECT m.user_id AS userId, m.role AS role, m.joined_at AS joinedAt
            FROM team_members m WHERE m.team_id = :teamId AND m.user_id = :userId
            """, nativeQuery = true)
    Optional<MemberRow> member(String teamId, String userId);

    @Modifying
    @Query(value = "DELETE FROM team_members WHERE team_id = :teamId AND user_id = :userId AND role <> 'OWNER'",
            nativeQuery = true)
    int removeMember(String teamId, String userId);

    /** Trưởng nhóm cũ thành MEMBER khi chuyển quyền. */
    @Modifying
    @Query(value = """
            UPDATE team_members SET role = 'MEMBER'
            WHERE team_id = :teamId AND user_id = :userId AND role = 'OWNER'
            """, nativeQuery = true)
    int demoteOwner(String teamId, String userId);

    /** Đổi vai trò của người không phải trưởng nhóm. */
    @Modifying
    @Query(value = """
            UPDATE team_members SET role = :newRole
            WHERE team_id = :teamId AND user_id = :userId AND role <> 'OWNER'
            """, nativeQuery = true)
    int changeMemberRole(String teamId, String userId, String newRole);

    Optional<Team> findByCreatedByAndIdempotencyKey(UUID creator, String key);

    interface Membership {
        String getTeamId();
        String getName();
        String getMyRole();
        int getMemberCount();

        default TeamRole role() {
            return TeamRole.valueOf(getMyRole());
        }
    }

    String MEMBERSHIP = """
            SELECT t.id AS teamId, t.name AS name, m.role AS myRole,
                   (SELECT COUNT(*) FROM team_members tm WHERE tm.team_id = t.id) AS memberCount
            FROM teams t JOIN team_members m ON m.team_id = t.id
            WHERE m.user_id = :userId
            """;

    @Query(value = MEMBERSHIP + " ORDER BY t.name, t.id", nativeQuery = true)
    List<Membership> listForUser(String userId);

    @Query(value = MEMBERSHIP + " AND t.id = :teamId", nativeQuery = true)
    Optional<Membership> membership(String userId, String teamId);

    @Modifying
    @Query(value = """
            INSERT INTO team_members (id, team_id, user_id, role, joined_via, joined_at)
            VALUES (:id, :teamId, :userId, 'OWNER', 'CREATOR', CURRENT_TIMESTAMP(6))
            """, nativeQuery = true)
    void addCreator(String id, String teamId, String userId);

    @Modifying
    @Query(value = """
            INSERT INTO team_members (id, team_id, user_id, role, joined_via, invitation_id, joined_at)
            VALUES (:id, :teamId, :userId, 'MEMBER', :via, :invitationId, :joinedAt)
            """, nativeQuery = true)
    void addMember(String id, String teamId, String userId, String via, String invitationId, java.time.Instant joinedAt);

    @Query(value = "SELECT COUNT(*) FROM team_members WHERE team_id = :teamId", nativeQuery = true)
    long memberCount(String teamId);

    @Modifying
    @Query(value = """
            INSERT INTO team_settings (team_id, llm_mode, updated_by, created_at, updated_at)
            VALUES (:teamId, 'EXTERNAL_API', :userId, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
            """, nativeQuery = true)
    void createSettings(String teamId, String userId);

    @Modifying
    @Query(value = """
            INSERT INTO team_focus_policies (team_id, updated_by, created_at, updated_at)
            VALUES (:teamId, :userId, CURRENT_TIMESTAMP(6), CURRENT_TIMESTAMP(6))
            """, nativeQuery = true)
    void createFocusPolicy(String teamId, String userId);
}
