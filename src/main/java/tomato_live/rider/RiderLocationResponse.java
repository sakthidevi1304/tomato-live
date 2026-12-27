package tomato_live.rider;

import java.math.BigDecimal;
import java.time.Instant;

public record RiderLocationResponse(
        String riderId,
        BigDecimal latitude,
        BigDecimal longitude,
        Instant updatedAt,
        boolean online) {
}
