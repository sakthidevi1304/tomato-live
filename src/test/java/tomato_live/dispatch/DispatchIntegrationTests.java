package tomato_live.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.common.ApiException;
import tomato_live.order.CreateOrderRequest;
import tomato_live.order.OrderResponse;
import tomato_live.order.OrderService;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.payment.PaymentTestSupport;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;

@SpringBootTest(properties = "app.dispatch.poll-interval-ms=60000")
@Transactional
class DispatchIntegrationTests {
    @Autowired
    private DispatchWorker dispatchWorker;

    @Autowired
    private OrderService orderService;

    @Autowired
    private RestaurantRepository restaurantRepository;

    @Autowired
    private RiderRepository riderRepository;

    @Autowired
    private RiderOfferRepository riderOfferRepository;

    @Autowired
    private DispatchJobRepository dispatchJobRepository;

    @Autowired
    private tomato_live.order.OrderRepository orderRepository;

    @Test
    void nearestAvailableRiderReceivesAThirtySecondOffer() {
        String restaurantId = createRestaurant();
        String nearestRiderId = createOnlineRider("1.010000", "103.000000", 2);
        String fartherRiderId = createOnlineRider("1.200000", "103.000000", 2);
        OrderResponse order = createOrder(restaurantId);

        dispatchWorker.pollQueue();

        List<OfferSummary> nearestOffers = riderOfferService().getOffers(nearestRiderId, nearestRiderId).offers();
        assertThat(nearestOffers).hasSize(1);
        assertThat(nearestOffers.getFirst().orderId()).isEqualTo(order.id());
        assertThat(riderOfferService().getOffers(fartherRiderId, fartherRiderId).offers()).isEmpty();
        RiderOfferEntity offer = riderOfferRepository.findById(nearestOffers.getFirst().offerId()).orElseThrow();
        assertThat(DurationBetween.milliseconds(offer.getCreatedAt(), offer.getExpiresAt()))
                .isBetween(29_000L, 30_000L);
    }

    @Test
    void expiredOfferTriesTheNextNearestRider() {
        String restaurantId = createRestaurant();
        String firstRiderId = createOnlineRider("1.010000", "103.000000", 2);
        String nextRiderId = createOnlineRider("1.020000", "103.000000", 2);
        createOrder(restaurantId);

        dispatchWorker.pollQueue();
        RiderOfferEntity firstOffer = riderOfferRepository
                .findCurrentByRiderId(firstRiderId, Instant.now()).getFirst();
        firstOffer.setExpiresAt(Instant.now().minusSeconds(1));
        riderOfferRepository.saveAndFlush(firstOffer);

        dispatchWorker.pollQueue();

        assertThat(firstOffer.getStatus()).isEqualTo(OfferStatus.EXPIRED);
        assertThat(riderOfferService().getOffers(firstRiderId, firstRiderId).offers()).isEmpty();
        List<OfferSummary> nextOffers = riderOfferService().getOffers(nextRiderId, nextRiderId).offers();
        assertThat(nextOffers).hasSize(1);
    }

    @Test
    void acceptanceIsIdempotentAndRiderCapacityCannotBeExceeded() {
        String restaurantId = createRestaurant();
        String riderId = createOnlineRider("1.010000", "103.000000", 1);
        createOrder(restaurantId);
        createOrder(restaurantId);

        dispatchWorker.pollQueue();

        List<OfferSummary> offers = riderOfferService().getOffers(riderId, riderId).offers();
        assertThat(offers).hasSize(2);
        RiderOfferService offerService = riderOfferService();
        OfferAcceptanceResponse accepted = offerService.acceptOffer(riderId, offers.getFirst().offerId(), riderId);
        OfferAcceptanceResponse replay = offerService.acceptOffer(riderId, offers.getFirst().offerId(), riderId);
        assertThat(accepted.status()).isEqualTo("ACCEPTED");
        assertThat(replay).isEqualTo(accepted);

        assertThatThrownBy(() -> offerService.acceptOffer(
                riderId, offers.get(1).offerId(), riderId))
                .isInstanceOf(ApiException.class)
                .extracting("status")
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(riderRepository.findById(riderId).orElseThrow().getActiveOrderCount()).isEqualTo(1);
    }

    private String createRestaurant() {
        String id = UUID.randomUUID().toString();
        restaurantRepository.saveAndFlush(new RestaurantEntity(id, "Dispatch test restaurant",
                new BigDecimal("1.000000"), new BigDecimal("103.000000"), true));
        return id;
    }

    private String createOnlineRider(String latitude, String longitude, int capacity) {
        String id = UUID.randomUUID().toString();
        RiderEntity rider = new RiderEntity(id, "Dispatch test rider", capacity);
        rider.updateLocation(new BigDecimal(latitude), new BigDecimal(longitude), Instant.now());
        riderRepository.saveAndFlush(rider);
        return id;
    }

    private OrderResponse createOrder(String restaurantId) {
        CreateOrderRequest request = new CreateOrderRequest(restaurantId, List.of(
                new CreateOrderRequest.OrderItemRequest("Dispatch test meal", 1,
                        new BigDecimal("12.00"))));
        OrderResponse order = orderService.createOrder(UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), request).order();
        PaymentTestSupport.markPaidAndQueue(orderRepository, dispatchJobRepository, order.id());
        return order;
    }

    @Autowired
    private RiderOfferService riderOfferService;

    private RiderOfferService riderOfferService() {
        return riderOfferService;
    }

    private static final class DurationBetween {
        private static long milliseconds(Instant start, Instant end) {
            return java.time.Duration.between(start, end).toMillis();
        }
    }
}
