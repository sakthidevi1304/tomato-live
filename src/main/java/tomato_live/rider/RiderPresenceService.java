package tomato_live.rider;

import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class RiderPresenceService {
    private final RiderRepository riderRepository;

    public RiderPresenceService(RiderRepository riderRepository) {
        this.riderRepository = riderRepository;
    }

    @Scheduled(fixedDelayString = "${app.rider.offline-check-ms:5000}")
    public void markStaleRidersOffline() {
        markOfflineBefore(Instant.now().minusSeconds(60));
    }

    public int markOfflineBefore(Instant cutoff) {
        return riderRepository.markOfflineAtOrBefore(cutoff);
    }
}
