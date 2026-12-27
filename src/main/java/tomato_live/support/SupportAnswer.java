package tomato_live.support;

import java.time.Instant;
import java.util.UUID;
import tomato_live.order.OrderStatus;

public record SupportAnswer(
        UUID orderId,
        OrderStatus status,
        String answer,
        String delayAssessment,
        String delayReason,
        Instant lastUpdatedAt) {
}
