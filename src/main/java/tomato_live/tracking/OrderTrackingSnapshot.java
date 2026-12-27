package tomato_live.tracking;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import tomato_live.order.OrderStatus;

public record OrderTrackingSnapshot(
        UUID orderId,
        OrderStatus status,
        BigDecimal total,
        String riderId,
        BigDecimal riderLatitude,
        BigDecimal riderLongitude,
        Instant riderLocationUpdatedAt) {

    public OrderStatusUpdate statusUpdate() {
        return new OrderStatusUpdate(orderId, status, total);
    }

    public RiderLocationUpdate riderLocationUpdate() {
        if (riderId == null || riderLatitude == null || riderLongitude == null
                || riderLocationUpdatedAt == null) {
            return null;
        }
        return new RiderLocationUpdate(orderId, riderId, riderLatitude, riderLongitude,
                riderLocationUpdatedAt);
    }
}
