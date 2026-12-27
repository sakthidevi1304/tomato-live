package tomato_live.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register/customer")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthTokenResponse registerCustomer(
            @Valid @RequestBody AuthRequests.CustomerRegistrationRequest request) {
        return authService.registerCustomer(request.displayName(), request.password());
    }

    @PostMapping("/login")
    public AuthTokenResponse login(@Valid @RequestBody AuthRequests.LoginRequest request) {
        return authService.login(request.actorId(), request.role(), request.password());
    }

    @PostMapping("/credentials")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public void provisionCredential(@Valid @RequestBody AuthRequests.ProvisionCredentialRequest request,
                                    @AuthenticationPrincipal Jwt jwt) {
        if (request.role() == ActorRole.ADMIN && request.actorId().equals(jwt.getSubject())) {
            throw new tomato_live.common.ApiException(HttpStatus.FORBIDDEN,
                    "An administrator cannot grant the admin role to their own account.");
        }
        authService.provisionCredential(request.actorId(), request.role(), request.password());
    }
}
