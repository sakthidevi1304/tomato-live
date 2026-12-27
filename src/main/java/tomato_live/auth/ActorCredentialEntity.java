package tomato_live.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "actor_credentials", uniqueConstraints = @UniqueConstraint(
        name = "uk_actor_credentials_actor_role", columnNames = {"actor_id", "role"}))
public class ActorCredentialEntity {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "actor_id", nullable = false, length = 80, updatable = false)
    private String actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20, updatable = false)
    private ActorRole role;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ActorCredentialEntity() {
    }

    public ActorCredentialEntity(String actorId, ActorRole role, String passwordHash) {
        this.id = UUID.randomUUID();
        this.actorId = actorId;
        this.role = role;
        this.passwordHash = passwordHash;
        this.createdAt = Instant.now();
    }

    public String getActorId() {
        return actorId;
    }

    public ActorRole getRole() {
        return role;
    }

    public String getPasswordHash() {
        return passwordHash;
    }
}
