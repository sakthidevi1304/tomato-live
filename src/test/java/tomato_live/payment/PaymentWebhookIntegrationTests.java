package tomato_live.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderService;
import tomato_live.order.PaymentStatus;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PaymentWebhookIntegrationTests {
    private static final String TEST_WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentWebhookEventRepository eventRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    private UUID orderId;

    @BeforeEach
    void createPendingOrder() {
        String restaurantId = UUID.randomUUID().toString();
        restaurantRepository.save(new RestaurantEntity(restaurantId, "Payment test restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));
        CreateOrderRequest request = new CreateOrderRequest(restaurantId, List.of(
                new CreateOrderRequest.OrderItemRequest("Payment test meal", 1,
                        new BigDecimal("9.25"))));
        orderId = orderService.createOrder(UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), request).order().id();
    }

    @Test
    void validSignedWebhookUpdatesPaymentOnce() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        String body = body(eventId, "payment.succeeded");

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature(Instant.now().getEpochSecond(), body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.event_id").value(eventId))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(eventRepository.findById(eventId)).isPresent();
    }

    @Test
    void invalidSignatureIsRejectedWithoutChangingPayment() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        String body = body(eventId, "payment.succeeded");
        long timestamp = Instant.now().getEpochSecond();

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=" + timestamp + ",v1=" + "0".repeat(64))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(eventRepository.findById(eventId)).isEmpty();
    }

    @Test
    void exactRequestReplayIsRejected() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        String body = body(eventId, "payment.succeeded");
        String signature = signature(Instant.now().getEpochSecond(), body);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        assertThat(eventRepository.findById(eventId)).isPresent();
    }

    @Test
    void sameEventIdWithMatchingPayloadAndFreshSignatureIsAcknowledgedAsDuplicate() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        String body = body(eventId, "payment.succeeded");
        long firstTimestamp = Instant.now().getEpochSecond();
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature(firstTimestamp, body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature(firstTimestamp + 1, body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.status").value("DUPLICATE"));

        assertThat(eventRepository.count()).isEqualTo(1);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void sameEventIdWithDifferentPayloadIsRejectedAsConflict() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        String originalBody = body(eventId, "payment.succeeded");
        String conflictingBody = body(eventId, "payment.failed");
        long timestamp = Instant.now().getEpochSecond();

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature(timestamp, originalBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(originalBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature(timestamp + 1, conflictingBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflictingBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        assertThat(eventRepository.count()).isEqualTo(1);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.SUCCEEDED);
    }

    private String body(String eventId, String eventType) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType
                + "\",\"order_id\":\"" + orderId + "\"}";
    }

    private String signature(long timestamp, String rawBody) throws Exception {
        byte[] signed = (timestamp + "." + rawBody).getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(mac.doFinal(signed));
    }
}
