package tomato_live.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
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
import tomato_live.dispatch.DispatchJobEntity;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.dispatch.DispatchJobStatus;
import tomato_live.dispatch.OfferStatus;
import tomato_live.dispatch.RiderOfferEntity;
import tomato_live.dispatch.RiderOfferRepository;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;
import tomato_live.payment.PaymentTestSupport;

@SpringBootTest(properties = "app.dispatch.enabled=false")
@AutoConfigureMockMvc
@Transactional
class OrderCancellationIntegrationTests {
    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private OrderService orderService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private DispatchJobRepository jobRepository;
    @Autowired private RiderOfferRepository offerRepository;
    @Autowired private RiderRepository riderRepository;
    @Autowired private RestaurantRepository restaurantRepository;

    @Test
    void cancellingOrderImmediatelyCancelsPendingOffersAndCompletesDispatchJob() throws Exception {
        Fixture fixture = fixture(1);

        cancelAsCustomer(fixture.orderId(), fixture.customerId());

        assertThat(offerRepository.findById(fixture.offers().getFirst().getId()).orElseThrow().getStatus())
                .isEqualTo(OfferStatus.CANCELLED);
        assertThat(jobRepository.findById(fixture.jobId()).orElseThrow().getStatus())
                .isEqualTo(DispatchJobStatus.COMPLETED);
    }

    @Test
    void restaurantCancellationReleasesActiveRiderCapacity() throws Exception {
        Fixture fixture = fixture(1);
        String riderId = fixture.riderIds().getFirst();
        accept(fixture.offers().getFirst(), riderId);
        transition(fixture.orderId(), fixture.restaurantId(), "RESTAURANT", "ACCEPTED");
        assertThat(riderRepository.findById(riderId).orElseThrow().getActiveOrderCount()).isEqualTo(1);

        transition(fixture.orderId(), fixture.restaurantId(), "RESTAURANT", "CANCELLED");

        assertThat(orderRepository.findById(fixture.orderId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(riderRepository.findById(riderId).orElseThrow().getActiveOrderCount()).isZero();
        assertThat(jobRepository.findById(fixture.jobId()).orElseThrow().getStatus())
                .isEqualTo(DispatchJobStatus.COMPLETED);
    }

    @Test
    void repeatedCancellationDoesNotReleaseRiderCapacityTwice() throws Exception {
        String riderId = createRider();
        Fixture cancelledOrder = fixture(riderId, 1);
        Fixture stillActiveOrder = fixture(riderId, 1);
        accept(cancelledOrder.offers().getFirst(), riderId);
        accept(stillActiveOrder.offers().getFirst(), riderId);
        assertThat(riderRepository.findById(riderId).orElseThrow().getActiveOrderCount()).isEqualTo(2);

        cancelAsCustomer(cancelledOrder.orderId(), cancelledOrder.customerId());
        cancelAsCustomer(cancelledOrder.orderId(), cancelledOrder.customerId());

        assertThat(riderRepository.findById(riderId).orElseThrow().getActiveOrderCount()).isEqualTo(1);
        assertThat(orderRepository.findById(stillActiveOrder.orderId()).orElseThrow().getRiderId())
                .isEqualTo(riderId);
    }

    @Test
    void cancelledOrderCannotBeAcceptedByAnotherRider() throws Exception {
        Fixture fixture = fixture(2);

        cancelAsCustomer(fixture.orderId(), fixture.customerId());
        RiderOfferEntity otherRiderOffer = fixture.offers().get(1);
        mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept",
                                otherRiderOffer.getRiderId(), otherRiderOffer.getId())
                        .header("Authorization", "Bearer "
                                + jwtTokenService.createToken(otherRiderOffer.getRiderId(), List.of("RIDER")))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isGone());

        assertThat(orderRepository.findById(fixture.orderId()).orElseThrow().getRiderId()).isNull();
        assertThat(riderRepository.findById(otherRiderOffer.getRiderId()).orElseThrow()
                .getActiveOrderCount()).isZero();
    }

    private Fixture fixture(int numberOfOffers) {
        return fixture(null, numberOfOffers);
    }

    private Fixture fixture(String sharedRiderId, int numberOfOffers) {
        String restaurantId = UUID.randomUUID().toString();
        restaurantRepository.saveAndFlush(new RestaurantEntity(restaurantId, "Cancellation restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));
        String customerId = UUID.randomUUID().toString();
        String orderIdempotencyKey = UUID.randomUUID().toString();
        UUID orderId = orderService.createOrder(customerId, orderIdempotencyKey,
                new CreateOrderRequest(restaurantId, List.of(
                        new CreateOrderRequest.OrderItemRequest("Cancellation meal", 1,
                                new BigDecimal("12.00")))))
                .order().id();
        PaymentTestSupport.markPaidAndQueue(orderRepository, jobRepository, orderId);
        DispatchJobEntity job = jobRepository.findAll().stream()
                .filter(candidate -> candidate.getOrderId().equals(orderId))
                .findFirst().orElseThrow();

        List<String> riderIds = new ArrayList<>();
        List<RiderOfferEntity> offers = new ArrayList<>();
        for (int index = 0; index < numberOfOffers; index++) {
            String riderId = index == 0 && sharedRiderId != null ? sharedRiderId : createRider();
            riderIds.add(riderId);
            RiderOfferEntity offer = offerRepository.saveAndFlush(new RiderOfferEntity(
                    job.getId(), orderId, riderId, Instant.now().plusSeconds(30)));
            offers.add(offer);
            if (index == 0) job.markOffered(offer.getId());
        }
        jobRepository.saveAndFlush(job);
        return new Fixture(orderId, customerId, restaurantId, job.getId(), riderIds, offers);
    }

    private String createRider() {
        String riderId = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(riderId, "Cancellation rider", 5);
        rider.updateLocation(new BigDecimal("1.000000"), new BigDecimal("103.000000"), Instant.now());
        riderRepository.saveAndFlush(rider);
        return riderId;
    }

    private void accept(RiderOfferEntity offer, String riderId) throws Exception {
        mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", riderId, offer.getId())
                        .header("Authorization", "Bearer "
                                + jwtTokenService.createToken(riderId, List.of("RIDER")))
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    private void cancelAsCustomer(UUID orderId, String customerId) throws Exception {
        transition(orderId, customerId, "CUSTOMER", "CANCELLED");
    }

    private void transition(UUID orderId, String actorId, String role, String target) throws Exception {
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header("Authorization", "Bearer "
                                + jwtTokenService.createToken(actorId, List.of(role)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + target + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(target));
    }

    private record Fixture(UUID orderId, String customerId, String restaurantId, UUID jobId,
                           List<String> riderIds, List<RiderOfferEntity> offers) {
    }
}
