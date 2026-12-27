package tomato_live.payment;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentWebhookEventRepository extends JpaRepository<PaymentWebhookEvent, String> {

    @Modifying
    @Query(value = """
            INSERT INTO payment_webhook_events
                (event_id, order_id, event_type, payload_hash, processed_at)
            VALUES (:eventId, :orderId, :eventType, :payloadHash, CURRENT_TIMESTAMP)
            ON CONFLICT (event_id) DO NOTHING
            """, nativeQuery = true)
    int claim(@Param("eventId") String eventId,
              @Param("orderId") java.util.UUID orderId,
              @Param("eventType") String eventType,
              @Param("payloadHash") String payloadHash);

    @Query("select event.payloadHash from PaymentWebhookEvent event where event.eventId = :eventId")
    Optional<String> findPayloadHashByEventId(@Param("eventId") String eventId);
}
