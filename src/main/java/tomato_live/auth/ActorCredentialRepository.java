package tomato_live.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActorCredentialRepository extends JpaRepository<ActorCredentialEntity, UUID> {
    Optional<ActorCredentialEntity> findByActorIdAndRole(String actorId, ActorRole role);

    boolean existsByActorIdAndRole(String actorId, ActorRole role);
}
