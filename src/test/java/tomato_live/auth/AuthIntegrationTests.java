package tomato_live.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.customer.CustomerEntity;
import tomato_live.customer.CustomerRepository;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;

@SpringBootTest(properties = "app.dispatch.enabled=false")
@AutoConfigureMockMvc
@Transactional
class AuthIntegrationTests {
    private static final String CUSTOMER_PASSWORD = "test-customer-password-1";
    private static final String ADMIN_PASSWORD = "test-admin-password-1";

    @Autowired private MockMvc mockMvc;
    @Autowired private AuthService authService;
    @Autowired private JwtDecoder jwtDecoder;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private RiderRepository riderRepository;

    @Test
    void customerRegistrationCannotSelectAdminRoleAndCustomerCanLogIn() throws Exception {
        MvcResult registered = mockMvc.perform(post("/api/auth/register/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Auth test customer","password":"%s","role":"ADMIN"}
                                """.formatted(CUSTOMER_PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andReturn();
        String actorId = property(registered, "actor_id");
        String customerToken = property(registered, "access_token");
        assertThat(jwtDecoder.decode(customerToken).getClaimAsStringList("roles"))
                .containsExactly("CUSTOMER");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(actorId, "RIDER", CUSTOMER_PASSWORD)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(actorId, "CUSTOMER", CUSTOMER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));

        mockMvc.perform(post("/api/auth/credentials")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actorId":"%s","role":"ADMIN","password":"test-admin-password-2"}
                                """.formatted(actorId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void bootstrappedAdminCanProvisionExistingActorRolesAndActorsCanAuthenticate() throws Exception {
        String adminId = "admin-" + UUID.randomUUID();
        authService.bootstrapAdmin(adminId, ADMIN_PASSWORD);
        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(adminId, "ADMIN", ADMIN_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();
        String adminToken = property(adminLogin, "access_token");

        String customerId = "customer-" + UUID.randomUUID();
        String restaurantId = "restaurant-" + UUID.randomUUID();
        String riderId = UUID.randomUUID().toString();
        restaurantRepository.saveAndFlush(new RestaurantEntity(restaurantId, "Auth restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));
        riderRepository.saveAndFlush(new RiderEntity(riderId, "Auth rider", 1));
        customerRepository.saveAndFlush(new CustomerEntity(customerId, "Auth customer"));

        provision(adminToken, customerId, "CUSTOMER", CUSTOMER_PASSWORD);
        provision(adminToken, restaurantId, "RESTAURANT", "test-restaurant-password-1");
        provision(adminToken, riderId, "RIDER", "test-rider-password-1");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(restaurantId, "RESTAURANT", "test-restaurant-password-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("RESTAURANT"));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(riderId, "RIDER", "test-rider-password-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("RIDER"));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(customerId, "CUSTOMER", CUSTOMER_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void wrongPasswordCannotAuthenticate() throws Exception {
        MvcResult registered = mockMvc.perform(post("/api/auth/register/customer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Password test customer","password":"%s"}
                                """.formatted(CUSTOMER_PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(login(property(registered, "actor_id"), "CUSTOMER",
                                "test-wrong-password-1")))
                .andExpect(status().isUnauthorized());
    }

    private void provision(String adminToken, String actorId, String role, String password)
            throws Exception {
        mockMvc.perform(post("/api/auth/credentials")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actorId":"%s","role":"%s","password":"%s"}
                                """.formatted(actorId, role, password)))
                .andExpect(status().isCreated());
    }

    private String login(String actorId, String role, String password) {
        return "{\"actorId\":\"" + actorId + "\",\"role\":\"" + role
                + "\",\"password\":\"" + password + "\"}";
    }

    private static String property(MvcResult result, String property) throws Exception {
        Matcher matcher = Pattern.compile("\\\"" + property + "\\\":\\\"([^\\\"]+)\\\"")
                .matcher(result.getResponse().getContentAsString());
        if (!matcher.find()) throw new AssertionError("Expected response property " + property + ".");
        return matcher.group(1);
    }
}
