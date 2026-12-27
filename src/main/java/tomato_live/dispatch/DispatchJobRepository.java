package tomato_live.dispatch;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DispatchJobRepository extends JpaRepository<DispatchJobEntity, UUID> {

    @Query(value = """
            SELECT job.*
            FROM dispatch_jobs job
            WHERE job.status = 'QUEUED' AND job.next_attempt_at <= :now
            ORDER BY job.created_at, job.id
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<DispatchJobEntity> lockQueuedBatch(@Param("now") Instant now,
                                            @Param("batchSize") int batchSize);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from DispatchJobEntity job where job.id = :id")
    Optional<DispatchJobEntity> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select job from DispatchJobEntity job where job.orderId = :orderId")
    Optional<DispatchJobEntity> findByOrderIdForUpdate(@Param("orderId") UUID orderId);
}
