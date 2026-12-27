package tomato_live.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tomato_live.common.ApiException;
import tomato_live.dispatch.DispatchJobEntity;
import tomato_live.dispatch.DispatchJobRepository;
import tomato_live.dispatch.OfferStatus;
import tomato_live.dispatch.RiderOfferEntity;
import tomato_live.dispatch.RiderOfferRepository;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;
import tomato_live.tracking.OrderChangedEvent;
import tomato_live.tracking.OrderTrackingSnapshot;

@Service
public class OrderService {
    private static final Set<String> ALL_ROLES = Set.of("CUSTOMER", "RESTAURANT", "RIDER", "ADMIN");

    private final OrderRepository orderRepository;
    private final OrderIdempotencyRepository idempotencyRepository;
    private final RestaurantRepository restaurantRepository;
    private final DispatchJobRepository dispatchJobRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher eventPublisher;

    public OrderService(OrderRepository orderRepository,
                        OrderIdempotencyRepository idempotencyRepository,
                        RestaurantRepository restaurantRepository,
                        DispatchJobRepository dispatchJobRepository,
                        RiderOfferRepository riderOfferRepository,
                        RiderRepository riderRepository,
                        ApplicationEventPublisher eventPublisher) {
        this.orderRepository = orderRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.restaurantRepository = restaurantRepository;
        this.dispatchJobRepository = dispatchJobRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.riderRepository = riderRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public CreateResult createOrder(String customerId, String idempotencyKey,
                                    CreateOrderRequest request) {
        if (!StringUtils.hasText(idempotencyKey) || idempotencyKey.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key is required and must be at most 128 characters.");
        }

        RestaurantEntity restaurant = restaurantRepository.findById(request.restaurantId().trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Restaurant was not found."));
        if (!restaurant.isAcceptingOrders()) {
            throw new ApiException(HttpStatus.CONFLICT, "Restaurant is not accepting orders.");
        }

        String payloadHash = hashRequest(request);
        idempotencyRepository.claim(UUID.randomUUID(), customerId,
                idempotencyKey, payloadHash);
        OrderIdempotency idempotency = idempotencyRepository
                .findByCustomerAndKeyForUpdate(customerId, idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Idempotency record was not created."));

        if (!MessageDigest.isEqual(
                idempotency.getPayloadHash().getBytes(StandardCharsets.US_ASCII),
                payloadHash.getBytes(StandardCharsets.US_ASCII))) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Idempotency-Key was already used with a different order request.");
        }
        if (idempotency.getOrderId() != null) {
            OrderEntity existing = orderRepository.findDetailedById(idempotency.getOrderId())
                    .orElseThrow(() -> new IllegalStateException("Idempotent order was not found."));
            return new CreateResult(OrderResponse.from(existing), true);
        }

        List<OrderItem> items = request.items().stream()
                .map(item -> new OrderItem(item.itemName().trim(), item.quantity(), item.unitPrice()))
                .toList();
        BigDecimal total = request.items().stream()
                .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.UNNECESSARY);
        if (total.precision() > 12) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Order total exceeds the supported limit.");
        }
        OrderEntity order = orderRepository.saveAndFlush(
                new OrderEntity(customerId, request.restaurantId().trim(), total, items));
        idempotency.setOrderId(order.getId());
        eventPublisher.publishEvent(new OrderChangedEvent(order.getId()));
        return new CreateResult(OrderResponse.from(order), false);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId, Jwt jwt) {
        OrderEntity order = findReadableOrder(orderId, jwt);
        return OrderResponse.from(order);
    }

    @Transactional(readOnly = true)
    public OrderSupportSnapshot getSupportSnapshot(UUID orderId, Jwt jwt) {
        OrderEntity order = findReadableOrder(orderId, jwt);
        return new OrderSupportSnapshot(order.getId(), order.getStatus(), order.getCreatedAt(),
                order.getUpdatedAt(), order.getRiderId() != null);
    }

    @Transactional(readOnly = true)
    public OrderTrackingSnapshot getTrackingSnapshot(UUID orderId, Jwt jwt) {
        return trackingSnapshot(findReadableOrder(orderId, jwt));
    }

    @Transactional(readOnly = true)
    public Optional<OrderTrackingSnapshot> getCurrentTrackingSnapshot(UUID orderId) {
        return orderRepository.findDetailedById(orderId).map(this::trackingSnapshot);
    }

    private OrderEntity findReadableOrder(UUID orderId, Jwt jwt) {
        OrderEntity order = orderRepository.findDetailedById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order was not found."));
        String actorId = jwt.getSubject();
        Set<String> roles = roles(jwt);
        boolean allowed = roles.contains("ADMIN")
                || (roles.contains("CUSTOMER") && order.getCustomerId().equals(actorId))
                || (roles.contains("RESTAURANT") && order.getRestaurantId().equals(actorId))
                || (roles.contains("RIDER") && actorId.equals(order.getRiderId()));
        if (!allowed) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Order was not found.");
        }
        return order;
    }

    private OrderTrackingSnapshot trackingSnapshot(OrderEntity order) {
        RiderEntity rider = order.getRiderId() == null
                ? null : riderRepository.findById(order.getRiderId()).orElse(null);
        return new OrderTrackingSnapshot(order.getId(), order.getStatus(), order.getTotal(),
                rider == null ? null : rider.getId(),
                rider == null ? null : rider.getLatitude(),
                rider == null ? null : rider.getLongitude(),
                rider == null ? null : rider.getLastLocationAt());
    }

    @Transactional
    public OrderResponse updateStatus(UUID orderId, OrderStatus target, Jwt jwt) {
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order was not found."));
        String actorId = jwt.getSubject();
        Set<String> roles = roles(jwt);
        OrderStatus current = order.getStatus();

        if (roles.contains("ADMIN")) {
            if (current == OrderStatus.CANCELLED && target == OrderStatus.CANCELLED) {
                cancelDispatch(order);
                return OrderResponse.from(order);
            }
            requireTransition(current, target);
        } else if (roles.contains("CUSTOMER")) {
            if (!order.getCustomerId().equals(actorId)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Order was not found.");
            }
            if (current == OrderStatus.CANCELLED && target == OrderStatus.CANCELLED) {
                cancelDispatch(order);
                return OrderResponse.from(order);
            }
            if (target != OrderStatus.CANCELLED || current != OrderStatus.PLACED) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "Customers may cancel an order only while it is PLACED.");
            }
        } else if (roles.contains("RESTAURANT")) {
            if (!order.getRestaurantId().equals(actorId)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Order was not found.");
            }
            if (current == OrderStatus.CANCELLED && target == OrderStatus.CANCELLED) {
                cancelDispatch(order);
                return OrderResponse.from(order);
            }
            if (target != OrderStatus.ACCEPTED && target != OrderStatus.READY
                    && target != OrderStatus.CANCELLED) {
                throw new ApiException(HttpStatus.FORBIDDEN,
                        "Restaurants may accept, mark ready, or cancel an eligible order.");
            }
            requireTransition(current, target);
        } else if (roles.contains("RIDER")) {
            if (!actorId.equals(order.getRiderId())) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Order was not found.");
            }
            if (target != OrderStatus.PICKED_UP && target != OrderStatus.DELIVERED) {
                throw new ApiException(HttpStatus.FORBIDDEN,
                        "Riders may mark an assigned order picked up or delivered.");
            }
            requireTransition(current, target);
        } else {
            throw new ApiException(HttpStatus.FORBIDDEN, "A supported role is required.");
        }

        if ((target == OrderStatus.ACCEPTED || target == OrderStatus.READY)
                && order.getPaymentStatus() != PaymentStatus.SUCCEEDED) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Order payment must succeed before the order can be accepted or marked ready.");
        }

        if (target == OrderStatus.CANCELLED) {
            cancelDispatch(order);
        }
        if ((target == OrderStatus.DELIVERED || target == OrderStatus.CANCELLED)
                && order.getRiderId() != null) {
            RiderEntity assignedRider = riderRepository.findByIdForUpdate(order.getRiderId())
                    .orElseThrow(() -> new IllegalStateException("Assigned rider was not found."));
            assignedRider.decrementActiveOrderCount();
        }
        order.setStatus(target);
        eventPublisher.publishEvent(new OrderChangedEvent(order.getId()));
        return OrderResponse.from(order);
    }

    private void cancelDispatch(OrderEntity order) {
        // Match offer expiry/acceptance lock order before locking the dispatch job.
        riderOfferRepository.findPendingByOrderIdForUpdate(order.getId());
        dispatchJobRepository.findByOrderIdForUpdate(order.getId())
                .ifPresent(DispatchJobEntity::complete);
        List<RiderOfferEntity> pendingOffers = riderOfferRepository
                .findPendingByOrderIdForUpdate(order.getId());
        pendingOffers.forEach(offer -> offer.setStatus(OfferStatus.CANCELLED));
    }

    private void requireTransition(OrderStatus current, OrderStatus target) {
        boolean allowed = switch (current) {
            case PLACED -> target == OrderStatus.ACCEPTED || target == OrderStatus.CANCELLED;
            case ACCEPTED -> target == OrderStatus.READY || target == OrderStatus.CANCELLED;
            case READY -> target == OrderStatus.PICKED_UP || target == OrderStatus.CANCELLED;
            case PICKED_UP -> target == OrderStatus.DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };
        if (!allowed) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Order cannot transition from " + current + " to " + target + ".");
        }
    }

    private Set<String> roles(Jwt jwt) {
        List<String> claimRoles = jwt.getClaimAsStringList("roles");
        if (claimRoles == null) {
            return Set.of();
        }
        return claimRoles.stream().filter(ALL_ROLES::contains).collect(Collectors.toUnmodifiableSet());
    }

    private String hashRequest(CreateOrderRequest request) {
        StringBuilder canonical = new StringBuilder()
                .append(request.restaurantId().trim()).append('\n');
        request.items().forEach(item -> canonical
                .append(item.itemName().trim().length()).append(':')
                .append(item.itemName().trim()).append('|')
                .append(item.quantity()).append('|')
                .append(item.unitPrice().setScale(2, RoundingMode.UNNECESSARY).toPlainString())
                .append('\n'));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }

    public record CreateResult(OrderResponse order, boolean replay) {
    }
}
