package tomato_live.auth;

import com.fasterxml.jackson.annotation.JsonProperty;

public record AuthTokenResponse(
        @JsonProperty("actor_id") String actorId,
        String role,
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("token_type") String tokenType) {

    public static AuthTokenResponse bearer(String actorId, ActorRole role, String token) {
        return new AuthTokenResponse(actorId, role.name(), token, "Bearer");
    }
}
