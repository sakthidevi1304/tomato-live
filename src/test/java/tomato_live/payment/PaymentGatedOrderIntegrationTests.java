package tomato_live.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.auth.JwtTokenService;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.dispatch.DispatchJobEntity;
import tomato_live.dispatch.RiderOfferEntity;
import tomato_live.dispatch.RiderOfferRepository;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderService;
import tomato_live.order.PaymentStatus;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;

@SpringBootTest(properties = "app.dispatch.enabled=false")
@AutoConfigureMockMvc
@Transactional
class PaymentGatedOrderIntegrationTests {
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private OrderService orderService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private DispatchJobRepository dispatchJobRepository;
    @Autowired private RiderOfferRepository riderOfferRepository;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private RiderRepository riderRepository;

    private UUID orderId;
    private String restaurantId;
    private String restaurantToken;

    @BeforeEach
    void createUnpaidOrder() {
        restaurantId = UUID.randomUUID().toString();
        restaurantRepository.save(new RestaurantEntity(restaurantId, "Payment gate restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));
        restaurantToken = jwtTokenService.createToken(restaurantId, List.of("RESTAURANT"));
        orderId = orderService.createOrder(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                new CreateOrderRequest(restaurantId, List.of(
                        new CreateOrderRequest.OrderItemRequest("Payment gate meal", 1,
                                new BigDecimal("10.00")))))
                .order().id();
    }

    @Test
    void unpaidOrderCannotBeAcceptedOrMarkedReadyAndDoesNotEnterDispatch() throws Exception {
        transition("ACCEPTED").andExpect(status().isConflict());

        OrderEntity legacyAcceptedOrder = orderRepository.findById(orderId).orElseThrow();
        legacyAcceptedOrder.setStatus(tomato_live.order.OrderStatus.ACCEPTED);
        orderRepository.flush();
        transition("READY").andExpect(status().isConflict());

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(dispatchJobRepository.findByOrderIdForUpdate(orderId)).isEmpty();
        assertThat(riderOfferRepository.findAll().stream()
                .noneMatch(offer -> offer.getOrderId().equals(orderId))).isTrue();
    }

    @Test
    void failedWebhookDoesNotEnableAcceptanceOrCreateDispatchWork() throws Exception {
        MvcResult result = sendWebhook("payment.failed", "evt_" + UUID.randomUUID(), true);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.FAILED);

        transition("ACCEPTED").andExpect(status().isConflict());
        assertThat(dispatchJobRepository.findByOrderIdForUpdate(orderId)).isEmpty();
    }

    @Test
    void invalidWebhookDoesNotEnableAcceptanceOrCreateDispatchWork() throws Exception {
        assertThat(sendWebhook("payment.succeeded", "evt_" + UUID.randomUUID(), false)
                .getResponse().getStatus()).isEqualTo(401);

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(dispatchJobRepository.findByOrderIdForUpdate(orderId)).isEmpty();
        transition("ACCEPTED").andExpect(status().isConflict());
    }

    @Test
    void successfulWebhookMarksPaidCreatesDispatchJobAndAllowsRestaurantAcceptance() throws Exception {
        sendWebhook("payment.succeeded", "evt_" + UUID.randomUUID(), true)
                .getResponse();

        assertThat(orderRepository.findById(orderId).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(dispatchJobRepository.findByOrderIdForUpdate(orderId)).isPresent();
        transition("ACCEPTED").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    @Test
    void duplicateSuccessfulWebhookCreatesOnlyOneDispatchJob() throws Exception {
        String eventId = "evt_" + UUID.randomUUID();
        String body = PaymentTestSupport.webhookBody(eventId, "payment.succeeded", orderId);
        long timestamp = Instant.now().getEpochSecond();
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", PaymentTestSupport.signature(timestamp, body))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", PaymentTestSupport.signature(timestamp + 1, body))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(true));

        assertThat(dispatchJobRepository.findByOrderIdForUpdate(orderId)).isPresent();
        assertThat(dispatchJobRepository.findAll().stream()
                .filter(job -> job.getOrderId().equals(orderId))).hasSize(1);
    }

    @Test
    void riderCannotAcceptAnOfferForAnUnpaidOrder() throws Exception {
        String riderId = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(riderId, "Unpaid test rider", 1);
        rider.updateLocation(new BigDecimal("1.010000"), new BigDecimal("103.010000"), Instant.now());
        riderRepository.save(rider);
        DispatchJobEntity job = dispatchJobRepository.saveAndFlush(new DispatchJobEntity(orderId));
        RiderOfferEntity offer = riderOfferRepository.saveAndFlush(new RiderOfferEntity(
                job.getId(), orderId, riderId, Instant.now().plusSeconds(30)));
        job.markOffered(offer.getId());
        dispatchJobRepository.saveAndFlush(job);

        mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", riderId, offer.getId())
                        .header("Authorization", "Bearer "
                                + jwtTokenService.createToken(riderId, List.of("RIDER")))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict());

        assertThat(orderRepository.findById(orderId).orElseThrow().getRiderId()).isNull();
        assertThat(riderRepository.findById(riderId).orElseThrow().getActiveOrderCount()).isZero();
    }

    private org.springframework.test.web.servlet.ResultActions transition(String target) throws Exception {
        return mockMvc.perform(post("/api/orders/{id}/status", orderId)
                .header("Authorization", "Bearer " + restaurantToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + target + "\"}"));
    }

    private MvcResult sendWebhook(String eventType, String eventId, boolean validSignature)
            throws Exception {
        String body = PaymentTestSupport.webhookBody(eventId, eventType, orderId);
        long timestamp = Instant.now().getEpochSecond();
        String signature = PaymentTestSupport.signature(timestamp, body);
        if (!validSignature) {
            signature = "t=" + timestamp + ",v1=" + "0".repeat(64);
        }
        return mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andReturn();
    }
}
