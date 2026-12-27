package tomato_live.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.customer.CustomerRepository;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderRepository;
import tomato_live.payment.PaymentWebhookService;
import tomato_live.payment.PaymentTestSupport;

@SpringBootTest(properties = "app.evaluation.actors.enabled=true")
@AutoConfigureMockMvc
@Transactional
class EvaluationActorIntegrationTests {
    @Autowired private MockMvc mockMvc;
    @Autowired private RiderRepository riderRepository;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private PaymentWebhookService paymentWebhookService;

    @Test
    void createsPersistedActorsWithTokensCapacityAndUsableRoleTokens() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"riders":1,"restaurants":1,"customers":1,
                                 "near":{"lat":1.3,"lng":103.8},"rider_capacity":3}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.riders[0].id").isNotEmpty())
                .andExpect(jsonPath("$.riders[0].token").isNotEmpty())
                .andExpect(jsonPath("$.riders[0].capacity").value(3))
                .andExpect(jsonPath("$.restaurants[0].token").isNotEmpty())
                .andExpect(jsonPath("$.customers[0].token").isNotEmpty())
                .andReturn();

        String response = result.getResponse().getContentAsString();
        String riderId = first(response, "riders", "id");
        String riderToken = first(response, "riders", "token");
        String restaurantId = first(response, "restaurants", "id");
        String restaurantToken = first(response, "restaurants", "token");
        String customerId = first(response, "customers", "id");
        String customerToken = first(response, "customers", "token");

        assertThat(riderRepository.findById(riderId)).isPresent();
        assertThat(riderRepository.findById(riderId).orElseThrow().getMaxConcurrentOrders()).isEqualTo(3);
        assertThat(restaurantRepository.findById(restaurantId)).isPresent();
        assertThat(customerRepository.findById(customerId)).isPresent();

        mockMvc.perform(post("/api/riders/{id}/location", riderId)
                        .header("Authorization", "Bearer " + riderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":1.3,\"longitude\":103.8}"))
                .andExpect(status().isOk());

        MvcResult orderResult = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "eval-" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"restaurantId":"%s","items":[{"itemName":"Meal","quantity":1,"unitPrice":12.50}]}
                                """.formatted(restaurantId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andReturn();
        String orderId = firstProperty(orderResult.getResponse().getContentAsString(), "id");
        PaymentTestSupport.deliverSucceeded(paymentWebhookService, java.util.UUID.fromString(orderId));
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header("Authorization", "Bearer " + restaurantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    private static String first(String json, String array, String property) {
        Matcher matcher = Pattern.compile("\\\"" + array + "\\\":\\[\\{.*?\\\""
                + property + "\\\":\\\"([^\\\"]+)\\\"").matcher(json);
        if (!matcher.find()) throw new AssertionError("Expected actor " + property + " in response.");
        return matcher.group(1);
    }

    private static String firstProperty(String json, String property) {
        Matcher matcher = Pattern.compile("\\\"" + property + "\\\":\\\"([^\\\"]+)\\\"")
                .matcher(json);
        if (!matcher.find()) throw new AssertionError("Expected " + property + " in response.");
        return matcher.group(1);
    }

    @Test
    void rejectsInvalidActorCountsAndCoordinates() throws Exception {
        mockMvc.perform(post("/api/eval/actors").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riders\":-1,\"restaurants\":0,\"customers\":0,"
                                + "\"near\":{\"lat\":95,\"lng\":103},\"rider_capacity\":0}"))
                .andExpect(status().isBadRequest());
    }
}
