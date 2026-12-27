package tomato_live.order;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OrderApiIntegrationTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @BeforeEach
    void addRestaurant() {
        restaurantRepository.save(new RestaurantEntity("rest-123", "Test restaurant",
                new java.math.BigDecimal("1.300000"), new java.math.BigDecimal("103.800000"), true));
    }

    @Test
    void orderCreationRequiresIdempotencyKey() throws Exception {
        String token = jwtTokenService.createToken(UUID.randomUUID().toString(), List.of("CUSTOMER"));

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.details.header").value("Idempotency-Key"));
    }

    @Test
    void orderCreationValidatesItemsAndCalculatesTotal() throws Exception {
        String token = jwtTokenService.createToken(UUID.randomUUID().toString(), List.of("CUSTOMER"));

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"restaurantId\":\"rest-123\",\"items\":["
                                + "{\"itemName\":\"Meal\",\"quantity\":0,\"unitPrice\":5.25}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request validation failed."));

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(10.5));
    }

    @Test
    void matchingIdempotencyReplayReturnsTheSameOrder() throws Exception {
        String customerId = UUID.randomUUID().toString();
        String token = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));
        String key = UUID.randomUUID().toString();
        long initialCount = orderRepository.count();

        MvcResult created = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25")))
                .andExpect(status().isCreated())
                .andReturn();
        String responseBody = created.getResponse().getContentAsString();
        String orderId = responseBody.replaceAll("(?s).*\\\"id\\\":\\\"([^\\\"]+)\\\".*", "$1");

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        org.assertj.core.api.Assertions.assertThat(orderRepository.count()).isEqualTo(initialCount + 1);
    }

    @Test
    void reusingAnIdempotencyKeyWithDifferentPayloadConflicts() throws Exception {
        String token = jwtTokenService.createToken(UUID.randomUUID().toString(), List.of("CUSTOMER"));
        String key = UUID.randomUUID().toString();
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25")))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("6.00")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void restaurantCanAdvanceOrderAndCustomerCannotCancelAfterAcceptance() throws Exception {
        String customerId = UUID.randomUUID().toString();
        String restaurantId = "restaurant-" + UUID.randomUUID();
        restaurantRepository.save(new RestaurantEntity(restaurantId, "Test restaurant",
                new java.math.BigDecimal("1.300000"), new java.math.BigDecimal("103.800000"), true));
        String customerToken = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));
        String restaurantToken = jwtTokenService.createToken(restaurantId, List.of("RESTAURANT"));
        MvcResult created = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25", restaurantId)))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = created.getResponse().getContentAsString()
                .replaceAll("(?s).*\\\"id\\\":\\\"([^\\\"]+)\\\".*", "$1");

        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header("Authorization", "Bearer " + restaurantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void customerCanReadOnlyTheirOwnOrder() throws Exception {
        String customerId = UUID.randomUUID().toString();
        String token = jwtTokenService.createToken(customerId, List.of("CUSTOMER"));
        MvcResult created = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest("5.25")))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = created.getResponse().getContentAsString()
                .replaceAll("(?s).*\\\"id\\\":\\\"([^\\\"]+)\\\".*", "$1");

        mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId));

        String otherCustomerToken = jwtTokenService.createToken(
                UUID.randomUUID().toString(), List.of("CUSTOMER"));
        mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header("Authorization", "Bearer " + otherCustomerToken))
                .andExpect(status().isNotFound());
    }

    private String validRequest(String unitPrice) {
        return validRequest(unitPrice, "rest-123");
    }

    private String validRequest(String unitPrice, String restaurantId) {
        return "{\"restaurantId\":\"" + restaurantId + "\",\"items\":["
                + "{\"itemName\":\"Meal\",\"quantity\":2,\"unitPrice\":" + unitPrice + "}]}";
    }
}
