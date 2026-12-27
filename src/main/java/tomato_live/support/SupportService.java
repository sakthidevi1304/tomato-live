package tomato_live.support;

import java.util.Locale;
import org.springframework.stereotype.Service;
import tomato_live.order.OrderStatus;
import tomato_live.order.OrderSupportSnapshot;
import tomato_live.order.OrderService;

@Service
public class SupportService {
    private final OrderService orderService;

    public SupportService(OrderService orderService) {
        this.orderService = orderService;
    }

    public SupportAnswer answer(SupportAskRequest request,
                                org.springframework.security.oauth2.jwt.Jwt jwt) {
        OrderSupportSnapshot order = orderService.getSupportSnapshot(request.orderId(), jwt);
        String stage = delayReason(order);
        boolean asksAboutDelay = isDelayQuestion(request.question());
        String answer;
        String delayAssessment;
        if (asksAboutDelay) {
            delayAssessment = "NOT_CONFIRMABLE_WITH_AVAILABLE_DATA";
            answer = "The latest stored order status is " + order.status() + ". Current stage: "
                    + stage + ". The database has no promised delivery time or recorded delay cause, "
                    + "so I cannot confirm a delay or provide an ETA.";
        } else {
            delayAssessment = "NOT_REQUESTED";
            answer = "The latest stored order status is " + order.status() + ". Current stage: "
                    + stage + ".";
        }
        return new SupportAnswer(order.orderId(), order.status(), answer, delayAssessment,
                stage, order.updatedAt());
    }

    private boolean isDelayQuestion(String question) {
        String normalized = question.toLowerCase(Locale.ROOT);
        return normalized.contains("delay") || normalized.contains("late")
                || normalized.contains("eta") || normalized.contains("arriv");
    }

    private String delayReason(OrderSupportSnapshot order) {
        return switch (order.status()) {
            case PLACED -> "WAITING_FOR_RESTAURANT";
            case ACCEPTED -> "RESTAURANT_PREPARATION";
            case READY -> order.riderAssigned()
                    ? "WAITING_FOR_RIDER_PICKUP" : "WAITING_FOR_RIDER_ASSIGNMENT";
            case PICKED_UP -> "IN_TRANSIT";
            case DELIVERED -> "DELIVERED";
            case CANCELLED -> "CANCELLED";
        };
    }
}
