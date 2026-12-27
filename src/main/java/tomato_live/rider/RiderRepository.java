package tomato_live.rider;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.transaction.annotation.Transactional;

public interface RiderRepository extends JpaRepository<RiderEntity, String> {

    @Query("select rider from RiderEntity rider where rider.enabled = true "
            + "and rider.online = true and rider.activeOrderCount < rider.maxConcurrentOrders "
            + "and rider.lastLocationAt > :locationCutoff")
    List<RiderEntity> findDispatchCandidates(@Param("locationCutoff") Instant locationCutoff);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select rider from RiderEntity rider where rider.id = :id")
    Optional<RiderEntity> findByIdForUpdate(@Param("id") String id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update RiderEntity rider set rider.online = false "
            + "where rider.online = true and "
            + "(rider.lastLocationAt is null or rider.lastLocationAt <= :cutoff)")
    int markOfflineAtOrBefore(@Param("cutoff") Instant cutoff);
}
