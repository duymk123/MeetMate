package vn.meetmate.team.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "team_invitations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TeamInvitation extends BaseEntity {
    @Id private UUID id;
    private UUID teamId;
    @Column(length = 254, nullable = false)
    private String email;
    @Enumerated(EnumType.STRING)
    @Column(columnDefinition = "varchar(10)")
    private InvitationStatus status;
    private UUID invitedBy;
    private Instant expiresAt;
    private Instant respondedAt;
    private UUID acceptedUserId;
    @Version private Long version;

    public TeamInvitation(UUID teamId, String email, UUID sender, Instant expiry) {
        this.id = UUID.randomUUID();
        this.teamId = teamId;
        this.email = email;
        renew(sender, expiry);
    }

    public void renew(UUID sender, Instant expiry) {
        status = InvitationStatus.PENDING;
        invitedBy = sender;
        expiresAt = expiry;
        respondedAt = null;
    }

    public void revoke(Instant now) {
        status = InvitationStatus.REVOKED;
        respondedAt = now;
    }

    public void accept(UUID user, Instant now) {
        status = InvitationStatus.ACCEPTED;
        acceptedUserId = user;
        respondedAt = now;
    }

    public void decline(Instant now) {
        status = InvitationStatus.DECLINED;
        respondedAt = now;
    }
}
