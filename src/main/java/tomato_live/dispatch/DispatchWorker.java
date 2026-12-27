package tomato_live.dispatch;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;
import tomato_live.order.PaymentStatus;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;

@Component
@ConditionalOnProperty(prefix = "app.dispatch", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DispatchWorker {
    private static final int BATCH_SIZE = 25;
    private static final Duration OFFER_LIFETIME = Duration.ofSeconds(30);
    private static final Duration NO_RIDER_RETRY = Duration.ofSeconds(5);

    private final DispatchJobRepository dispatchJobRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;

    public DispatchWorker(DispatchJobRepository dispatchJobRepository,
                          RiderOfferRepository riderOfferRepository,
                          OrderRepository orderRepository,
                          RestaurantRepository restaurantRepository,
                          RiderRepository riderRepository) {
        this.dispatchJobRepository = dispatchJobRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.orderRepository = orderRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.poll-interval-ms:1000}")
    @Transactional
    public void pollQueue() {
        Instant now = Instant.now();
        expireOffers(now);
        dispatchJobRepository.flush();

        List<DispatchJobEntity> queued = dispatchJobRepository.lockQueuedBatch(now, BATCH_SIZE);
        for (DispatchJobEntity job : queued) {
            dispatch(job, now);
        }
    }

    private void expireOffers(Instant now) {
        List<RiderOfferEntity> expiredOffers = riderOfferRepository.lockExpiredBatch(now, BATCH_SIZE);
        for (RiderOfferEntity offer : expiredOffers) {
            offer.setStatus(OfferStatus.EXPIRED);
            DispatchJobEntity job = dispatchJobRepository.findByIdForUpdate(offer.getDispatchJobId())
                    .orElse(null);
            if (job != null && job.getStatus() == DispatchJobStatus.OFFERED
                    && offer.getId().equals(job.getCurrentOfferId())) {
                job.requeue(now);
            }
        }
    }

    private void dispatch(DispatchJobEntity job, Instant now) {
        OrderEntity order = orderRepository.findById(job.getOrderId()).orElse(null);
        if (order == null || order.getStatus() == OrderStatus.CANCELLED
                || order.getStatus() == OrderStatus.DELIVERED) {
            job.complete();
            return;
        }
        if (order.getPaymentStatus() != PaymentStatus.SUCCEEDED) {
            if (order.getPaymentStatus() == PaymentStatus.FAILED) {
                job.complete();
            } else {
                job.requeue(now.plus(NO_RIDER_RETRY));
            }
            return;
        }
        RestaurantEntity restaurant = restaurantRepository.findById(order.getRestaurantId()).orElse(null);
        if (restaurant == null) {
            job.requeue(now.plus(NO_RIDER_RETRY));
            return;
        }

        Set<String> previouslyOffered = new HashSet<>(
                riderOfferRepository.findPreviouslyOfferedRiderIds(job.getId()));
        List<RiderEntity> candidates = riderRepository.findDispatchCandidates(now.minusSeconds(60));
        RiderEntity nearest = candidates.stream()
                .filter(rider -> rider.getLatitude() != null && rider.getLongitude() != null)
                .filter(rider -> !previouslyOffered.contains(rider.getId()))
                .min(Comparator.comparingDouble(rider -> distanceMeters(
                        restaurant.getLatitude(), restaurant.getLongitude(),
                        rider.getLatitude(), rider.getLongitude())))
                .orElse(null);
        if (nearest == null) {
            job.requeue(now.plus(NO_RIDER_RETRY));
            return;
        }

        RiderOfferEntity offer = riderOfferRepository.save(new RiderOfferEntity(
                job.getId(), order.getId(), nearest.getId(), now.plus(OFFER_LIFETIME)));
        job.markOffered(offer.getId());
    }

    private double distanceMeters(BigDecimal latitudeOne, BigDecimal longitudeOne,
                                  BigDecimal latitudeTwo, BigDecimal longitudeTwo) {
        double latOneRadians = Math.toRadians(latitudeOne.doubleValue());
        double latTwoRadians = Math.toRadians(latitudeTwo.doubleValue());
        double latDelta = latTwoRadians - latOneRadians;
        double lonDelta = Math.toRadians(longitudeTwo.doubleValue() - longitudeOne.doubleValue());
        double haversine = Math.sin(latDelta / 2) * Math.sin(latDelta / 2)
                + Math.cos(latOneRadians) * Math.cos(latTwoRadians)
                * Math.sin(lonDelta / 2) * Math.sin(lonDelta / 2);
        return 6_371_000 * 2 * Math.atan2(Math.sqrt(haversine), Math.sqrt(1 - haversine));
    }
}
