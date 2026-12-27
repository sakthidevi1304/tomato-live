package tomato_live.order;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderIdempotencyRepository extends JpaRepository<OrderIdempotency, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO order_idempotency
                (id, customer_id, idempotency_key, payload_hash, created_at)
            VALUES (:id, :customerId, :idempotencyKey, :payloadHash, CURRENT_TIMESTAMP)
            ON CONFLICT (customer_id, idempotency_key) DO NOTHING
            """, nativeQuery = true)
    int claim(@Param("id") UUID id,
              @Param("customerId") String customerId,
              @Param("idempotencyKey") String idempotencyKey,
              @Param("payloadHash") String payloadHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select idem from OrderIdempotency idem "
            + "where idem.customerId = :customerId and idem.idempotencyKey = :idempotencyKey")
    Optional<OrderIdempotency> findByCustomerAndKeyForUpdate(
            @Param("customerId") String customerId,
            @Param("idempotencyKey") String idempotencyKey);
}
