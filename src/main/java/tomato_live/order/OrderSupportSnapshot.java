package tomato_live.order;

import java.time.Instant;
import java.util.UUID;

public record OrderSupportSnapshot(
        UUID orderId,
        OrderStatus status,
        Instant createdAt,
        Instant updatedAt,
        boolean riderAssigned) {
}
