package tomato_live.tracking;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RiderLocationUpdate(
        UUID orderId,
        String riderId,
        BigDecimal latitude,
        BigDecimal longitude,
        Instant updatedAt) {
}
