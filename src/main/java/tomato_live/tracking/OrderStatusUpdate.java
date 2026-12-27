package tomato_live.tracking;

import java.math.BigDecimal;
import java.util.UUID;
import tomato_live.order.OrderStatus;

public record OrderStatusUpdate(UUID id, OrderStatus status, BigDecimal total) {
}
