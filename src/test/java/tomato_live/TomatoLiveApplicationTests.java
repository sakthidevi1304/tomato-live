package tomato_live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tomato_live.auth.JwtTokenService;

@SpringBootTest
@AutoConfigureMockMvc
class TomatoLiveApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Test
    void contextLoads() {
    }

    @Test
    void issuedJwtContainsSubjectAndRoles() {
        String token = jwtTokenService.createToken("actor-123", List.of("customer"));

        var decoded = jwtDecoder.decode(token);

        assertThat(decoded.getSubject()).isEqualTo("actor-123");
        assertThat(decoded.getClaimAsStringList("roles")).containsExactly("CUSTOMER");
    }

    @Test
    void protectedOrderEndpointReturnsStructuredUnauthorizedError() throws Exception {
        mockMvc.perform(get("/api/orders/order-123"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/api/orders/order-123"));
    }

    @Test
    void wrongRoleCannotCreateOrder() throws Exception {
        String token = jwtTokenService.createToken("restaurant-123", List.of("RESTAURANT"));

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }
}
