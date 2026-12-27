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
@Table(name = "dispatch_jobs", uniqueConstraints = @UniqueConstraint(
        name = "uk_dispatch_job_order", columnNames = "order_id"))
public class DispatchJobEntity {
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private DispatchJobStatus status;

    @Column(name = "current_offer_id")
    private UUID currentOfferId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    protected DispatchJobEntity() {
    }

    public DispatchJobEntity(UUID orderId) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.status = DispatchJobStatus.QUEUED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.nextAttemptAt = this.createdAt;
    }

    public void markOffered(UUID offerId) {
        this.status = DispatchJobStatus.OFFERED;
        this.currentOfferId = offerId;
        this.updatedAt = Instant.now();
    }

    public void requeue(Instant nextAttemptAt) {
        this.status = DispatchJobStatus.QUEUED;
        this.currentOfferId = null;
        this.nextAttemptAt = nextAttemptAt;
        this.updatedAt = Instant.now();
    }

    public void complete() {
        this.status = DispatchJobStatus.COMPLETED;
        this.currentOfferId = null;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public DispatchJobStatus getStatus() {
        return status;
    }

    public UUID getCurrentOfferId() {
        return currentOfferId;
    }
}
