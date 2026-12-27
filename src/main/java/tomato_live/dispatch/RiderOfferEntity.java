package tomato_live.dispatch;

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
@Table(name = "rider_offers", uniqueConstraints = @UniqueConstraint(
        name = "uk_rider_offer_job_rider", columnNames = {"dispatch_job_id", "rider_id"}))
public class RiderOfferEntity {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "dispatch_job_id", nullable = false, updatable = false)
    private UUID dispatchJobId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "rider_id", nullable = false, length = 80, updatable = false)
    private String riderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private OfferStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected RiderOfferEntity() {
    }

    public RiderOfferEntity(UUID dispatchJobId, UUID orderId, String riderId, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.dispatchJobId = dispatchJobId;
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = OfferStatus.PENDING;
        this.createdAt = Instant.now();
        this.expiresAt = expiresAt;
    }

    public void setStatus(OfferStatus status) {
        this.status = status;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getDispatchJobId() {
        return dispatchJobId;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getRiderId() {
        return riderId;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
