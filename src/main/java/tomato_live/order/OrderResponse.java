package tomato_live.order;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderResponse(UUID id, OrderStatus status, BigDecimal total) {
    static OrderResponse from(OrderEntity order) {
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotal());
    }
}
