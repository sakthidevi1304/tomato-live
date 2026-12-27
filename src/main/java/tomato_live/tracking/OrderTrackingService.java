package tomato_live.tracking;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tomato_live.common.ApiException;
import tomato_live.order.OrderRepository;
import tomato_live.order.OrderService;
import tomato_live.order.OrderStatus;

@Service
public class OrderTrackingService {
    private static final List<OrderStatus> TERMINAL_STATUSES =
            List.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED);

    private final ConcurrentHashMap<UUID, SubscriberGroup> subscribers = new ConcurrentHashMap<>();
    private final OrderService orderService;
    private final OrderRepository orderRepository;

    public OrderTrackingService(OrderService orderService, OrderRepository orderRepository) {
        this.orderService = orderService;
        this.orderRepository = orderRepository;
    }

    @Scheduled(fixedDelayString = "${app.tracking.heartbeat-ms:15000}")
    public void sendHeartbeats() {
        subscribers.forEach((orderId, group) -> {
            synchronized (group) {
                if (subscribers.get(orderId) != group) {
                    return;
                }
                for (SseEmitter emitter : Set.copyOf(group.emitters)) {
                    try {
                        emitter.send(SseEmitter.event().comment("keep-alive"));
                    } catch (IOException | IllegalStateException exception) {
                        remove(orderId, group, emitter);
                        emitter.complete();
                    }
                }
            }
        });
    }

    public SseEmitter subscribe(UUID orderId, org.springframework.security.oauth2.jwt.Jwt jwt) {
        SseEmitter emitter = new SseEmitter(0L);
        SubscriberGroup group;
        while (true) {
            group = subscribers.computeIfAbsent(orderId, ignored -> new SubscriberGroup());
            synchronized (group) {
                if (subscribers.get(orderId) != group) {
                    continue;
                }
                try {
                    OrderTrackingSnapshot initial = orderService.getTrackingSnapshot(orderId, jwt);
                    registerCallbacks(orderId, group, emitter);
                    group.emitters.add(emitter);
                    send(emitter, "order-status", initial.statusUpdate());
                    RiderLocationUpdate location = initial.riderLocationUpdate();
                    if (location != null) {
                        send(emitter, "rider-location", location);
                    }
                    return emitter;
                } catch (RuntimeException exception) {
                    if (group.emitters.isEmpty()) {
                        subscribers.remove(orderId, group);
                    }
                    throw exception;
                }
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onOrderChanged(OrderChangedEvent event) {
        SubscriberGroup group = subscribers.get(event.orderId());
        if (group == null) {
            return;
        }
        orderService.getCurrentTrackingSnapshot(event.orderId()).ifPresent(snapshot -> {
            sendToGroup(event.orderId(), group, "order-status", snapshot.statusUpdate());
            if (event.includeRiderLocation()) {
                RiderLocationUpdate location = snapshot.riderLocationUpdate();
                if (location != null) {
                    sendToGroup(event.orderId(), group, "rider-location", location);
                }
            }
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onRiderLocationChanged(RiderLocationChangedEvent event) {
        List<UUID> orderIds = orderRepository.findActiveOrderIdsByRiderId(
                event.riderId(), TERMINAL_STATUSES);
        for (UUID orderId : orderIds) {
            SubscriberGroup group = subscribers.get(orderId);
            if (group != null) {
                sendToGroup(orderId, group, "rider-location", new RiderLocationUpdate(
                        orderId, event.riderId(), event.latitude(), event.longitude(), event.updatedAt()));
            }
        }
    }

    int subscriberCount(UUID orderId) {
        SubscriberGroup group = subscribers.get(orderId);
        if (group == null) {
            return 0;
        }
        synchronized (group) {
            return group.emitters.size();
        }
    }

    private void registerCallbacks(UUID orderId, SubscriberGroup group, SseEmitter emitter) {
        Runnable cleanup = () -> remove(orderId, group, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(ignored -> cleanup.run());
    }

    private void sendToGroup(UUID orderId, SubscriberGroup group, String eventName, Object data) {
        synchronized (group) {
            if (subscribers.get(orderId) != group) {
                return;
            }
            for (SseEmitter emitter : Set.copyOf(group.emitters)) {
                if (!send(emitter, eventName, data)) {
                    remove(orderId, group, emitter);
                }
            }
        }
    }

    private boolean send(SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException exception) {
            emitter.complete();
            return false;
        }
    }

    private void remove(UUID orderId, SubscriberGroup group, SseEmitter emitter) {
        synchronized (group) {
            group.emitters.remove(emitter);
            if (group.emitters.isEmpty()) {
                subscribers.remove(orderId, group);
            }
        }
    }

    private static final class SubscriberGroup {
        private final Set<SseEmitter> emitters = ConcurrentHashMap.newKeySet();
    }
}
