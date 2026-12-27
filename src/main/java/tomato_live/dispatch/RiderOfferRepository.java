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

public interface RiderOfferRepository extends JpaRepository<RiderOfferEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select offer from RiderOfferEntity offer where offer.id = :id")
    Optional<RiderOfferEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query("select offer.orderId from RiderOfferEntity offer "
            + "where offer.id = :id and offer.riderId = :riderId")
    Optional<UUID> findOrderIdByIdAndRiderId(@Param("id") UUID id,
                                             @Param("riderId") String riderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select offer from RiderOfferEntity offer where offer.orderId = :orderId "
            + "and offer.status = tomato_live.dispatch.OfferStatus.PENDING")
    List<RiderOfferEntity> findPendingByOrderIdForUpdate(@Param("orderId") UUID orderId);

    @Query(value = """
            SELECT offer.*
            FROM rider_offers offer
            WHERE offer.status = 'PENDING' AND offer.expires_at <= :now
            ORDER BY offer.expires_at, offer.id
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<RiderOfferEntity> lockExpiredBatch(@Param("now") Instant now,
                                            @Param("batchSize") int batchSize);

    @Query("select offer.riderId from RiderOfferEntity offer where offer.dispatchJobId = :jobId")
    List<String> findPreviouslyOfferedRiderIds(@Param("jobId") UUID jobId);

    @Query("select offer from RiderOfferEntity offer where offer.riderId = :riderId "
            + "and offer.status = tomato_live.dispatch.OfferStatus.PENDING "
            + "and offer.expiresAt > :now order by offer.createdAt")
    List<RiderOfferEntity> findCurrentByRiderId(@Param("riderId") String riderId,
                                                @Param("now") Instant now);
}
