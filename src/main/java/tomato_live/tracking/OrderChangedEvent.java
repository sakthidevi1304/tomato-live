package tomato_live.tracking;

import java.util.UUID;

public record OrderChangedEvent(UUID orderId, boolean includeRiderLocation) {
    public OrderChangedEvent(UUID orderId) {
        this(orderId, false);
    }
}
