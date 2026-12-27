package tomato_live.payment;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tomato_live.dispatch.DispatchJobEntity;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderRepository;
import tomato_live.order.PaymentStatus;

public final class PaymentTestSupport {
    private static final String WEBHOOK_TEST_SECRET = "whsec_aiopen_r2_test";

    private PaymentTestSupport() {
    }

    public static PaymentWebhookResponse deliverSucceeded(PaymentWebhookService service,
                                                           UUID orderId) {
        String body = webhookBody("evt_" + UUID.randomUUID(), "payment.succeeded", orderId);
        long timestamp = Instant.now().getEpochSecond();
        return service.process(signature(timestamp, body), body.getBytes(StandardCharsets.UTF_8));
    }

    public static String webhookBody(String eventId, String eventType, UUID orderId) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType
                + "\",\"order_id\":\"" + orderId + "\"}";
    }

    public static String signature(long timestamp, String body) {
        try {
            byte[] signed = (timestamp + "." + body).getBytes(StandardCharsets.UTF_8);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(WEBHOOK_TEST_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(mac.doFinal(signed));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not create a test webhook signature.", exception);
        }
    }

    public static void markPaidAndQueue(OrderRepository orderRepository,
                                        DispatchJobRepository dispatchJobRepository,
                                        UUID orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalStateException("Test order was not found."));
        order.setPaymentStatus(PaymentStatus.SUCCEEDED);
        dispatchJobRepository.saveAndFlush(new DispatchJobEntity(orderId));
    }
}
