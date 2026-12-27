package tomato_live.tracking;

import java.math.BigDecimal;
import java.time.Instant;

public record RiderLocationChangedEvent(
        String riderId,
        BigDecimal latitude,
        BigDecimal longitude,
        Instant updatedAt) {
}
