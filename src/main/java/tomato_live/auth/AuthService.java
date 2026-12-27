package tomato_live.auth;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tomato_live.common.ApiException;
import tomato_live.customer.CustomerEntity;
import tomato_live.customer.CustomerRepository;
import tomato_live.restaurant.RestaurantRepository;
import tomato_live.rider.RiderRepository;

@Service
public class AuthService {
    private static final int MAX_BCRYPT_PASSWORD_BYTES = 72;

    private final ActorCredentialRepository credentialRepository;
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;

    public AuthService(ActorCredentialRepository credentialRepository,
                       CustomerRepository customerRepository,
                       RestaurantRepository restaurantRepository,
                       RiderRepository riderRepository,
                       PasswordEncoder passwordEncoder,
                       JwtTokenService jwtTokenService) {
        this.credentialRepository = credentialRepository;
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
    }

    @Transactional
    public AuthTokenResponse registerCustomer(String displayName, String password) {
        validatePassword(password);
        String actorId = java.util.UUID.randomUUID().toString();
        customerRepository.save(new CustomerEntity(actorId, displayName.trim()));
        credentialRepository.save(new ActorCredentialEntity(actorId, ActorRole.CUSTOMER,
                passwordEncoder.encode(password)));
        return tokenFor(actorId, ActorRole.CUSTOMER);
    }

    @Transactional(readOnly = true)
    public AuthTokenResponse login(String actorId, ActorRole role, String password) {
        validatePassword(password);
        ActorCredentialEntity credential = credentialRepository.findByActorIdAndRole(actorId, role)
                .orElseThrow(this::invalidCredentials);
        if (!passwordEncoder.matches(password, credential.getPasswordHash())) {
            throw invalidCredentials();
        }
        return tokenFor(credential.getActorId(), credential.getRole());
    }

    @Transactional
    public void provisionCredential(String actorId, ActorRole role, String password) {
        validatePassword(password);
        if (!actorExists(actorId, role)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Actor was not found for the requested role.");
        }
        if (credentialRepository.existsByActorIdAndRole(actorId, role)) {
            throw new ApiException(HttpStatus.CONFLICT, "Credentials already exist for this actor and role.");
        }
        credentialRepository.save(new ActorCredentialEntity(actorId, role, passwordEncoder.encode(password)));
    }

    @Transactional
    public void bootstrapAdmin(String actorId, String password) {
        if (!StringUtils.hasText(actorId)) {
            throw new IllegalStateException("AUTH_BOOTSTRAP_ADMIN_ID must be configured when admin bootstrap is enabled.");
        }
        validateBootstrapPassword(password);
        if (!credentialRepository.existsByActorIdAndRole(actorId, ActorRole.ADMIN)) {
            credentialRepository.saveAndFlush(new ActorCredentialEntity(actorId, ActorRole.ADMIN,
                    passwordEncoder.encode(password)));
        }
    }

    private boolean actorExists(String actorId, ActorRole role) {
        return switch (role) {
            case CUSTOMER -> customerRepository.existsById(actorId);
            case RESTAURANT -> restaurantRepository.existsById(actorId);
            case RIDER -> riderRepository.existsById(actorId);
            case ADMIN -> true;
        };
    }

    private AuthTokenResponse tokenFor(String actorId, ActorRole role) {
        return AuthTokenResponse.bearer(actorId, role, jwtTokenService.createToken(actorId,
                List.of(role.name())));
    }

    private ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Actor ID, role, or password is invalid.");
    }

    private void validatePassword(String password) {
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_PASSWORD_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Password exceeds the supported length.");
        }
    }

    private void validateBootstrapPassword(String password) {
        if (!StringUtils.hasText(password) || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_PASSWORD_BYTES) {
            throw new IllegalStateException("AUTH_BOOTSTRAP_ADMIN_PASSWORD must be 12 to 72 UTF-8 bytes.");
        }
    }
}
