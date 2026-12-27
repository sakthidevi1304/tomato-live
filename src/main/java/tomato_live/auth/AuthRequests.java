package tomato_live.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AuthRequests {
    private AuthRequests() {
    }

    public record CustomerRegistrationRequest(
            @NotBlank @Size(max = 160) String displayName,
            @NotBlank @Size(min = 12, max = 72) String password) {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 80) String actorId,
            @NotNull ActorRole role,
            @NotBlank @Size(min = 12, max = 72) String password) {
    }

    public record ProvisionCredentialRequest(
            @NotBlank @Size(max = 80) String actorId,
            @NotNull ActorRole role,
            @NotBlank @Size(min = 12, max = 72) String password) {
    }
}
