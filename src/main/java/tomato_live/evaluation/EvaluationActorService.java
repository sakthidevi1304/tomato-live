package tomato_live.evaluation;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tomato_live.auth.JwtTokenService;
import tomato_live.common.ApiException;
import tomato_live.customer.CustomerEntity;
import tomato_live.customer.CustomerRepository;
import tomato_live.restaurant.RestaurantEntity;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderEntity;
import tomato_live.rider.RiderRepository;

@Service
public class EvaluationActorService {
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final CustomerRepository customerRepository;
    private final JwtTokenService jwtTokenService;
    private final boolean enabled;

    public EvaluationActorService(RiderRepository riderRepository,
                                  RestaurantRepository restaurantRepository,
                                  CustomerRepository customerRepository,
                                  JwtTokenService jwtTokenService,
                                  @Value("${app.evaluation.actors.enabled:false}") boolean enabled) {
        this.riderRepository = riderRepository;
        this.restaurantRepository = restaurantRepository;
        this.customerRepository = customerRepository;
        this.jwtTokenService = jwtTokenService;
        this.enabled = enabled;
    }

    @Transactional
    public CreateActorsResponse createActors(CreateActorsRequest request) {
        if (!enabled) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Evaluation actor creation is disabled.");
        }
        BigDecimal lat = request.near().lat();
        BigDecimal lng = request.near().lng();
        List<ActorSummary> riders = new ArrayList<>();
        List<ActorSummary> restaurants = new ArrayList<>();
        List<ActorSummary> customers = new ArrayList<>();

        for (int i = 0; i < request.riders(); i++) {
            String id = UUID.randomUUID().toString();
            RiderEntity rider = new RiderEntity(id, "Evaluation rider " + (i + 1),
                    request.riderCapacity());
            rider.updateLocation(lat, lng, Instant.now());
            riderRepository.save(rider);
            riders.add(ActorSummary.rider(id, jwtTokenService.createToken(id, List.of("RIDER")),
                    request.riderCapacity()));
        }
        for (int i = 0; i < request.restaurants(); i++) {
            String id = UUID.randomUUID().toString();
            restaurantRepository.save(new RestaurantEntity(id, "Evaluation restaurant " + (i + 1),
                    lat, lng, true));
            restaurants.add(ActorSummary.of(id,
                    jwtTokenService.createToken(id, List.of("RESTAURANT"))));
        }
        for (int i = 0; i < request.customers(); i++) {
            String id = UUID.randomUUID().toString();
            customerRepository.save(new CustomerEntity(id, "Evaluation customer " + (i + 1)));
            customers.add(ActorSummary.of(id,
                    jwtTokenService.createToken(id, List.of("CUSTOMER"))));
        }
        return new CreateActorsResponse(riders, restaurants, customers);
    }
}
