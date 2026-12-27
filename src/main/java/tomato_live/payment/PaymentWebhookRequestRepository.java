package tomato_live.payment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentWebhookRequestRepository
        extends JpaRepository<PaymentWebhookRequestReceipt, String> {

    @Modifying
    @Query(value = """
            INSERT INTO payment_webhook_requests (fingerprint, received_at)
            VALUES (:fingerprint, CURRENT_TIMESTAMP)
            ON CONFLICT (fingerprint) DO NOTHING
            """, nativeQuery = true)
    int claim(@Param("fingerprint") String fingerprint);
}
