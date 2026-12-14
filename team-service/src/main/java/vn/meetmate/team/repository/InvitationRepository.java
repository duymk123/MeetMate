package vn.meetmate.team.repository;

import org.springframework.data.jpa.repository.*;
import vn.meetmate.team.entity.*;
import java.time.Instant;
import java.util.*;

public interface InvitationRepository extends JpaRepository<TeamInvitation, UUID> {
    Optional<TeamInvitation> findByIdAndTeamId(UUID id, UUID teamId);

    @Query("""
            select i from TeamInvitation i where i.teamId = :teamId
            and (:status is null or i.status = :status) order by i.createdAt desc, i.id
            """)
    List<TeamInvitation> list(UUID teamId, InvitationStatus status);

    @Query("select i.email from TeamInvitation i where i.teamId = :teamId and i.status = PENDING")
    Set<String> pendingEmails(UUID teamId);

    @Modifying
    @Query("""
            update TeamInvitation i set i.status = EXPIRED, i.updatedAt = :now, i.version = i.version + 1
            where i.status = PENDING and i.expiresAt <= :now and (:teamId is null or i.teamId = :teamId)
            """)
    int expire(UUID teamId, Instant now);
}
