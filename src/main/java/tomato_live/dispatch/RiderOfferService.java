package tomato_live.dispatch;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.common.ApiException;
import tomato_live.order.OrderEntity;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderStatus;
import tomato_live.order.PaymentStatus;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;
import tomato_live.tracking.OrderChangedEvent;

@Service
public class RiderOfferService {
    private final RiderOfferRepository offerRepository;
    private final DispatchJobRepository jobRepository;
    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher eventPublisher;

    public RiderOfferService(RiderOfferRepository offerRepository,
                             DispatchJobRepository jobRepository,
                             OrderRepository orderRepository,
                             RiderRepository riderRepository,
                             ApplicationEventPublisher eventPublisher) {
        this.offerRepository = offerRepository;
        this.jobRepository = jobRepository;
        this.orderRepository = orderRepository;
        this.riderRepository = riderRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public OffersResponse getOffers(String riderId, String actorId) {
        requireOwnRiderId(riderId, actorId);
        List<OfferSummary> offers = offerRepository.findCurrentByRiderId(riderId, Instant.now())
                .stream()
                .map(offer -> new OfferSummary(offer.getId(), offer.getOrderId()))
                .toList();
        return new OffersResponse(offers);
    }

    @Transactional
    public OfferAcceptanceResponse acceptOffer(String riderId, UUID offerId, String actorId) {
        requireOwnRiderId(riderId, actorId);
        UUID orderId = offerRepository.findOrderIdByIdAndRiderId(offerId, riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Offer was not found."));
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order was not found."));
        RiderOfferEntity offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Offer was not found."));
        if (!offer.getRiderId().equals(riderId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Offer was not found.");
        }
        if (order.getPaymentStatus() != PaymentStatus.SUCCEEDED) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Order payment must succeed before a rider can accept an offer.");
        }

        if (offer.getStatus() == OfferStatus.ACCEPTED) {
            if (riderId.equals(order.getRiderId())
                    && order.getStatus() != OrderStatus.CANCELLED
                    && order.getStatus() != OrderStatus.DELIVERED) {
                return new OfferAcceptanceResponse(offer.getId(), offer.getOrderId(), "ACCEPTED");
            }
            throw new ApiException(HttpStatus.CONFLICT, "Offer is no longer available.");
        }
        if (offer.getStatus() != OfferStatus.PENDING) {
            throw new ApiException(HttpStatus.GONE, "Offer has expired or is no longer available.");
        }

        DispatchJobEntity job = jobRepository.findByIdForUpdate(offer.getDispatchJobId())
                .orElseThrow(() -> new IllegalStateException("Dispatch job was not found."));
        if (job.getStatus() != DispatchJobStatus.OFFERED
                || !offer.getId().equals(job.getCurrentOfferId())) {
            throw new ApiException(HttpStatus.CONFLICT, "Offer is no longer the active offer for this order.");
        }
        Instant now = Instant.now();
        if (!now.isBefore(offer.getExpiresAt())) {
            throw new ApiException(HttpStatus.GONE, "Offer has expired.");
        }

        if (!order.getId().equals(offer.getOrderId())) {
            throw new ApiException(HttpStatus.CONFLICT, "Offer is no longer available for this order.");
        }
        if (order.getRiderId() != null || order.getStatus() == OrderStatus.CANCELLED
                || order.getStatus() == OrderStatus.DELIVERED) {
            throw new ApiException(HttpStatus.CONFLICT, "Order is no longer available for assignment.");
        }

        RiderEntity rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Rider was not found."));
        if (!rider.hasCapacity() || !rider.isOnlineAt(now)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Rider is offline or has reached concurrent order capacity.");
        }

        rider.incrementActiveOrderCount();
        order.setRiderId(riderId);
        offer.setStatus(OfferStatus.ACCEPTED);
        job.complete();
        eventPublisher.publishEvent(new OrderChangedEvent(order.getId(), true));
        return new OfferAcceptanceResponse(offer.getId(), order.getId(), "ACCEPTED");
    }

    private void requireOwnRiderId(String riderId, String actorId) {
        if (!riderId.equals(actorId)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Riders may access only their own offers.");
        }
    }
}
