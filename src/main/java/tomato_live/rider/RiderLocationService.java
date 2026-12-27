package tomato_live.rider;

import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.common.ApiException;
import tomato_live.tracking.RiderLocationChangedEvent;

@Service
public class RiderLocationService {
    private final RiderRepository riderRepository;
    private final ApplicationEventPublisher eventPublisher;

    public RiderLocationService(RiderRepository riderRepository,
                                ApplicationEventPublisher eventPublisher) {
        this.riderRepository = riderRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public RiderLocationResponse updateLocation(String riderId, String actorId, boolean administrator,
                                                RiderLocationRequest request) {
        if (!administrator && !riderId.equals(actorId)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Riders may update only their own location.");
        }
        RiderEntity rider = riderRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Rider was not found."));
        Instant updatedAt = Instant.now();
        rider.updateLocation(request.latitude(), request.longitude(), updatedAt);
        eventPublisher.publishEvent(new RiderLocationChangedEvent(
                riderId, request.latitude(), request.longitude(), updatedAt));
        return new RiderLocationResponse(rider.getId(), rider.getLatitude(), rider.getLongitude(),
                rider.getLastLocationAt(), rider.isOnline());
    }
}
