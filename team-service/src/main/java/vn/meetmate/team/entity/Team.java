package vn.meetmate.team.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.util.UUID;

@Entity
@Table(name = "teams")
@Getter
@NoArgsConstructor(access = lombok.AccessLevel.PROTECTED)
public class Team extends BaseEntity {
    @Id
    private UUID id;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(length = 500)
    private String description;
    @Column(nullable = false, length = 64)
    private String timezone;
    private UUID ownerId;
    private UUID createdBy;
    @Column(length = 100)
    private String idempotencyKey;
    @Column(columnDefinition = "char(64)")
    private String requestHash;
    @Version
    private Long version;

    public void transferOwnership(UUID newOwnerId) {
        this.ownerId = newOwnerId;
    }

    public Team(String name, String description, String timezone, UUID creator, String key, String hash) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.description = description;
        this.timezone = timezone;
        this.ownerId = creator;
        this.createdBy = creator;
        this.idempotencyKey = key;
        this.requestHash = hash;
    }
}
