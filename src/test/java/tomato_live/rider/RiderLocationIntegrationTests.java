package tomato_live.rider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.auth.JwtTokenService;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RiderLocationIntegrationTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private RiderRepository riderRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private RiderPresenceService riderPresenceService;

    @Test
    void riderLocationIsStoredAndSetsRiderOnline() throws Exception {
        String riderId = UUID.randomUUID().toString();
        riderRepository.saveAndFlush(new RiderEntity(riderId, "Test rider", 2));
        String token = jwtTokenService.createToken(riderId, List.of("RIDER"));

        mockMvc.perform(post("/api/riders/{id}/location", riderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":1.2345,\"longitude\":103.8198}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riderId").value(riderId))
                .andExpect(jsonPath("$.online").value(true));

        RiderEntity updated = riderRepository.findById(riderId).orElseThrow();
        assertThat(updated.getLatitude()).isEqualByComparingTo("1.2345");
        assertThat(updated.getLongitude()).isEqualByComparingTo("103.8198");
        assertThat(updated.getLastLocationAt()).isNotNull();
        assertThat(updated.isOnline()).isTrue();
    }

    @Test
    void riderCannotUpdateAnotherRidersLocation() throws Exception {
        String riderId = UUID.randomUUID().toString();
        riderRepository.saveAndFlush(new RiderEntity(riderId, "Target rider", 1));
        String otherRiderToken = jwtTokenService.createToken(
                UUID.randomUUID().toString(), List.of("RIDER"));

        mockMvc.perform(post("/api/riders/{id}/location", riderId)
                        .header("Authorization", "Bearer " + otherRiderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":1.0,\"longitude\":103.0}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidCoordinatesAreRejected() throws Exception {
        String riderId = UUID.randomUUID().toString();
        riderRepository.saveAndFlush(new RiderEntity(riderId, "Test rider", 1));
        String token = jwtTokenService.createToken(riderId, List.of("RIDER"));

        mockMvc.perform(post("/api/riders/{id}/location", riderId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":91,\"longitude\":103}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request validation failed."));
    }

    @Test
    void riderIsMarkedOfflineAfterLocationBecomesStale() {
        String riderId = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(riderId, "Stale rider", 1);
        rider.updateLocation(new BigDecimal("1.0"), new BigDecimal("103.0"), Instant.now());
        riderRepository.saveAndFlush(rider);

        int changed = riderPresenceService.markOfflineBefore(Instant.now().plusSeconds(61));

        assertThat(changed).isGreaterThanOrEqualTo(1);
        assertThat(riderRepository.findById(riderId).orElseThrow().isOnline()).isFalse();
    }

    @Test
    void restaurantCoordinatesAndAvailabilityArePersisted() {
        String restaurantId = UUID.randomUUID().toString();
        RestaurantEntity restaurant = new RestaurantEntity(restaurantId, "Test restaurant",
                new BigDecimal("1.300000"), new BigDecimal("103.800000"), true);

        restaurantRepository.saveAndFlush(restaurant);

        RestaurantEntity stored = restaurantRepository.findById(restaurantId).orElseThrow();
        assertThat(stored.getLatitude()).isEqualByComparingTo("1.300000");
        assertThat(stored.isAcceptingOrders()).isTrue();
    }
}
