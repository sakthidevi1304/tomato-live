package tomato_live.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tomato_live.auth.JwtTokenService;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderIdempotencyRepository;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderService;
import tomato_live.payment.PaymentTestSupport;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;

@SpringBootTest(properties = "app.dispatch.poll-interval-ms=60000")
@AutoConfigureMockMvc
class DispatchConcurrencyIntegrationTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private DispatchWorker dispatchWorker;

    @Autowired
    private RiderOfferRepository offerRepository;

    @Autowired
    private DispatchJobRepository jobRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderIdempotencyRepository idempotencyRepository;

    @Autowired
    private RiderRepository riderRepository;

    @Autowired
    private RestaurantRepository restaurantRepository;

    private UUID testOrderId;
    private String testRestaurantId;
    private Set<String> testRiderIds = Set.of();

    @AfterEach
    void removeTestRows() {
        if (testOrderId != null) {
            offerRepository.deleteAll(offerRepository.findAll().stream()
                    .filter(offer -> offer.getOrderId().equals(testOrderId)).toList());
            jobRepository.deleteAll(jobRepository.findAll().stream()
                    .filter(job -> job.getOrderId().equals(testOrderId)).toList());
            idempotencyRepository.deleteAll(idempotencyRepository.findAll().stream()
                    .filter(key -> testOrderId.equals(key.getOrderId())).toList());
            orderRepository.deleteById(testOrderId);
        }
        if (!testRiderIds.isEmpty()) {
            riderRepository.deleteAllById(testRiderIds);
        }
        if (testRestaurantId != null) {
            restaurantRepository.deleteById(testRestaurantId);
        }
    }

    @Test
    void simultaneousAcceptRequestsAssignTheOrderToOnlyOneRider() throws Exception {
        Fixture fixture = createFixture(true);
        RiderOfferEntity activeOffer = awaitOffer(fixture.orderId());
        String assignedRiderId = activeOffer.getRiderId();
        String otherRiderId = fixture.riderIds().stream()
                .filter(id -> !id.equals(assignedRiderId)).findFirst().orElseThrow();
        String token = jwtTokenService.createToken(assignedRiderId, List.of("RIDER"));
        String path = "/api/riders/" + assignedRiderId + "/offers/"
                + activeOffer.getId() + "/accept";

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> acceptRequest = () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent request start timed out.");
            }
            return mockMvc.perform(post(path)
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON))
                    .andReturn().getResponse().getStatus();
        };

        try {
            Future<Integer> first = executor.submit(acceptRequest);
            Future<Integer> second = executor.submit(acceptRequest);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            assertThat(first.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(20, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            executor.shutdownNow();
        }

        OrderEntity assignedOrder = orderRepository.findById(fixture.orderId()).orElseThrow();
        assertThat(assignedOrder.getRiderId()).isEqualTo(assignedRiderId);
        assertThat(riderRepository.findById(assignedRiderId).orElseThrow().getActiveOrderCount()).isEqualTo(1);
        assertThat(riderRepository.findById(otherRiderId).orElseThrow().getActiveOrderCount()).isZero();
        long assignedRiders = riderRepository.findAllById(fixture.riderIds()).stream()
                .filter(rider -> rider.getActiveOrderCount() > 0).count();
        assertThat(assignedRiders).isEqualTo(1);
    }

    @Test
    void acceptingAnExpiredOfferReturnsGoneAndDoesNotAssignTheOrder() throws Exception {
        Fixture fixture = createFixture(false);
        RiderOfferEntity offer = awaitOffer(fixture.orderId());
        offer.setExpiresAt(Instant.now().minusSeconds(1));
        offerRepository.saveAndFlush(offer);
        String token = jwtTokenService.createToken(offer.getRiderId(), List.of("RIDER"));

        int status = mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept",
                                offer.getRiderId(), offer.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getStatus();

        assertThat(status).isEqualTo(410);
        assertThat(orderRepository.findById(fixture.orderId()).orElseThrow().getRiderId()).isNull();
        assertThat(riderRepository.findById(offer.getRiderId()).orElseThrow().getActiveOrderCount()).isZero();
    }

    @Test
    void differentRidersRacingForOneOrderCannotBothBeAssigned() throws Exception {
        Fixture fixture = createFixture(true);
        RiderOfferEntity activeOffer = awaitOffer(fixture.orderId());
        String otherRiderId = fixture.riderIds().stream()
                .filter(id -> !id.equals(activeOffer.getRiderId())).findFirst().orElseThrow();
        DispatchJobEntity job = jobRepository.findAll().stream()
                .filter(candidate -> candidate.getOrderId().equals(fixture.orderId()))
                .findFirst().orElseThrow();
        RiderOfferEntity competingOffer = offerRepository.saveAndFlush(new RiderOfferEntity(
                job.getId(), fixture.orderId(), otherRiderId, Instant.now().plusSeconds(30)));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> activeRiderRequest = () -> acceptAtStartGate(
                ready, start, activeOffer.getRiderId(), activeOffer.getId());
        Callable<Integer> competingRiderRequest = () -> acceptAtStartGate(
                ready, start, otherRiderId, competingOffer.getId());
        try {
            Future<Integer> active = executor.submit(activeRiderRequest);
            Future<Integer> competing = executor.submit(competingRiderRequest);
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(active.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(competing.get(20, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            executor.shutdownNow();
        }

        assertThat(orderRepository.findById(fixture.orderId()).orElseThrow().getRiderId())
                .isEqualTo(activeOffer.getRiderId());
        assertThat(riderRepository.findAllById(fixture.riderIds()).stream()
                .filter(rider -> rider.getActiveOrderCount() > 0).count()).isEqualTo(1);
    }

    private int acceptAtStartGate(CountDownLatch ready, CountDownLatch start,
                                  String riderId, UUID offerId) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent request start timed out.");
        }
        String token = jwtTokenService.createToken(riderId, List.of("RIDER"));
        return mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", riderId, offerId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getStatus();
    }

    private RiderOfferEntity awaitOffer(UUID orderId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            RiderOfferEntity offer = offerRepository.findAll().stream()
                    .filter(candidate -> candidate.getOrderId().equals(orderId))
                    .findFirst().orElse(null);
            if (offer != null) return offer;
            dispatchWorker.pollQueue();
            Thread.sleep(25);
        }
        throw new AssertionError("Dispatch did not create an offer for the test order.");
    }

    private Fixture createFixture(boolean twoRiders) {
        testRestaurantId = UUID.randomUUID().toString();
        restaurantRepository.saveAndFlush(new RestaurantEntity(testRestaurantId, "Concurrency test restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));

        String firstRiderId = createOnlineRider("1.010000");
        String secondRiderId = twoRiders ? createOnlineRider("1.020000") : null;
        testRiderIds = secondRiderId == null ? Set.of(firstRiderId) : Set.of(firstRiderId, secondRiderId);

        CreateOrderRequest request = new CreateOrderRequest(testRestaurantId, List.of(
                new CreateOrderRequest.OrderItemRequest("Concurrency test meal", 1,
                        new BigDecimal("12.00"))));
        testOrderId = orderService.createOrder(UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), request).order().id();
        PaymentTestSupport.markPaidAndQueue(orderRepository, jobRepository, testOrderId);
        return new Fixture(testOrderId, testRiderIds);
    }

    private String createOnlineRider(String latitude) {
        String riderId = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(riderId, "Concurrency test rider", 2);
        rider.updateLocation(new BigDecimal(latitude), new BigDecimal("103.000000"), Instant.now());
        riderRepository.saveAndFlush(rider);
        return riderId;
    }

    private record Fixture(UUID orderId, Set<String> riderIds) {
    }
}
