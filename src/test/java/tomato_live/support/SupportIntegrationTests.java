package tomato_live.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.auth.JwtTokenService;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderService;
import tomato_live.order.OrderStatus;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.payment.PaymentWebhookService;
import tomato_live.payment.PaymentTestSupport;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SupportIntegrationTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private OrderService orderService;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private PaymentWebhookService paymentWebhookService;

    private UUID orderId;
    private String customerId;
    private String restaurantId;

    @BeforeEach
    void createOrder() {
        customerId = UUID.randomUUID().toString();
        restaurantId = UUID.randomUUID().toString();
        restaurantRepository.save(new RestaurantEntity(restaurantId, "Support test restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));
        CreateOrderRequest request = new CreateOrderRequest(restaurantId, List.of(
                new CreateOrderRequest.OrderItemRequest("Support test meal", 1,
                        new BigDecimal("11.00"))));
        orderId = orderService.createOrder(customerId, UUID.randomUUID().toString(), request)
                .order().id();
    }

    @Test
    void answersStatusFromTheStoredOrder() throws Exception {
        String token = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(orderId, "What is my order status?")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.delayReason").value("WAITING_FOR_RESTAURANT"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("PLACED")));
    }

    @Test
    void missingOrderIsNotInvented() throws Exception {
        String token = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(UUID.randomUUID(), "Where is my order?")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Order was not found."));
    }

    @Test
    void delayQuestionUsesCurrentStageAndDoesNotInventAnEta() throws Exception {
        PaymentTestSupport.deliverSucceeded(paymentWebhookService, orderId);
        String restaurantToken = jwtTokenService.createToken(restaurantId, List.of("RESTAURANT"));
        orderService.updateStatus(orderId, OrderStatus.ACCEPTED, jwtDecoder.decode(restaurantToken));
        String customerToken = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(orderId, "Why is my order delayed? What is the ETA?")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.delayAssessment").value("NOT_CONFIRMABLE_WITH_AVAILABLE_DATA"))
                .andExpect(jsonPath("$.delayReason").value("RESTAURANT_PREPARATION"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString(
                        "no promised delivery time or recorded delay cause")));
    }

    private String request(UUID requestedOrderId, String question) {
        return "{\"orderId\":\"" + requestedOrderId + "\",\"question\":\"" + question + "\"}";
    }
}
