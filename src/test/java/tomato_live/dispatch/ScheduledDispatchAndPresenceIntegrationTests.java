package tomato_live.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderIdempotencyRepository;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderService;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;
import tomato_live.payment.PaymentTestSupport;

@SpringBootTest(properties = {
        "app.dispatch.enabled=true",
        "app.dispatch.poll-interval-ms=100",
        "app.rider.offline-check-ms=100"
})
class ScheduledDispatchAndPresenceIntegrationTests {
    @Autowired private OrderService orderService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderIdempotencyRepository idempotencyRepository;
    @Autowired private DispatchJobRepository jobRepository;
    @Autowired private RiderOfferRepository offerRepository;
    @Autowired private RestaurantRepository restaurantRepository;
    @Autowired private RiderRepository riderRepository;

    private UUID orderId;
    private String restaurantId;
    private String riderId;

    @Test
    void schedulerDispatchesQueuedOrderWithoutDirectWorkerCall() throws Exception {
        restaurantId = UUID.randomUUID().toString();
        restaurantRepository.saveAndFlush(new RestaurantEntity(restaurantId, "Scheduled restaurant",
                new BigDecimal("80.000000"), new BigDecimal("170.000000"), true));
        riderId = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(riderId, "Scheduled rider", 1);
        rider.updateLocation(new BigDecimal("80.000000"), new BigDecimal("170.000000"), Instant.now());
        riderRepository.saveAndFlush(rider);
        orderId = orderService.createOrder(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                new CreateOrderRequest(restaurantId, List.of(
                        new CreateOrderRequest.OrderItemRequest("Scheduled meal", 1,
                                new BigDecimal("12.00")))))
                .order().id();
        PaymentTestSupport.markPaidAndQueue(orderRepository, jobRepository, orderId);

        await(() -> offerRepository.findAll().stream()
                .anyMatch(offer -> offer.getOrderId().equals(orderId)), 5_000);

        RiderOfferEntity offer = offerRepository.findAll().stream()
                .filter(candidate -> candidate.getOrderId().equals(orderId))
                .findFirst().orElseThrow();
        assertThat(offer.getRiderId()).isEqualTo(riderId);
        assertThat(offer.getStatus()).isEqualTo(OfferStatus.PENDING);
    }

    @Test
    void scheduledPresenceCheckMarksRiderOfflineOnceItsLocationIsOverSixtySecondsOld() throws Exception {
        riderId = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(riderId, "Stale scheduled rider", 1);
        rider.updateLocation(new BigDecimal("80.000000"), new BigDecimal("170.000000"),
                Instant.now().minusSeconds(61));
        riderRepository.saveAndFlush(rider);

        await(() -> riderRepository.findById(riderId).map(stored -> !stored.isOnline()).orElse(false),
                5_000);

        assertThat(riderRepository.findById(riderId).orElseThrow().isOnline()).isFalse();
    }

    private static void await(BooleanSupplier condition, long timeoutMillis) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(25);
        }
        assertThat(condition.getAsBoolean()).as("condition should become true within timeout").isTrue();
    }

    @AfterEach
    void removeTestRows() {
        if (orderId != null) {
            offerRepository.deleteAll(offerRepository.findAll().stream()
                    .filter(offer -> offer.getOrderId().equals(orderId)).toList());
            jobRepository.deleteAll(jobRepository.findAll().stream()
                    .filter(job -> job.getOrderId().equals(orderId)).toList());
            idempotencyRepository.deleteAll(idempotencyRepository.findAll().stream()
                    .filter(key -> orderId.equals(key.getOrderId())).toList());
            orderRepository.deleteById(orderId);
        }
        if (riderId != null) riderRepository.deleteById(riderId);
        if (restaurantId != null) restaurantRepository.deleteById(restaurantId);
    }
}
