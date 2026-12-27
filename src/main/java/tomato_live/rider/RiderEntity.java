package tomato_live.rider;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "riders")
public class RiderEntity {
    @Id
    @Column(name = "id", nullable = false, length = 80)
    private String id;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    @Column(name = "max_concurrent_orders", nullable = false)
    private int maxConcurrentOrders;

    @Column(name = "active_order_count", nullable = false)
    private int activeOrderCount;

    @Column(name = "latitude", precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(name = "last_location_at")
    private Instant lastLocationAt;

    @Column(name = "online", nullable = false)
    private boolean online;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    protected RiderEntity() {
    }

    public RiderEntity(String id, String displayName, int maxConcurrentOrders) {
        this.id = id;
        this.displayName = displayName;
        this.maxConcurrentOrders = maxConcurrentOrders;
        this.activeOrderCount = 0;
        this.online = false;
        this.enabled = true;
    }

    public void updateLocation(BigDecimal latitude, BigDecimal longitude, Instant updatedAt) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.lastLocationAt = updatedAt;
        this.online = enabled;
    }

    public boolean isOnlineAt(Instant now) {
        return enabled && online && lastLocationAt != null
                && !lastLocationAt.isBefore(now.minusSeconds(60));
    }

    public boolean hasCapacity() {
        return enabled && online && activeOrderCount < maxConcurrentOrders;
    }

    public void incrementActiveOrderCount() {
        if (!hasCapacity()) {
            throw new IllegalStateException("Rider does not have available order capacity.");
        }
        activeOrderCount++;
    }

    public void decrementActiveOrderCount() {
        if (activeOrderCount > 0) {
            activeOrderCount--;
        }
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getMaxConcurrentOrders() {
        return maxConcurrentOrders;
    }

    public int getActiveOrderCount() {
        return activeOrderCount;
    }

    public BigDecimal getLatitude() {
        return latitude;
    }

    public BigDecimal getLongitude() {
        return longitude;
    }

    public Instant getLastLocationAt() {
        return lastLocationAt;
    }

    public boolean isOnline() {
        return online;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) {
            this.online = false;
        }
    }
}
