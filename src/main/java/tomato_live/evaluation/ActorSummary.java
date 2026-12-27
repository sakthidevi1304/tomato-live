package tomato_live.evaluation;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ActorSummary(String id, String token, Integer capacity) {
    public static ActorSummary of(String id, String token) {
        return new ActorSummary(id, token, null);
    }

    public static ActorSummary rider(String id, String token, int capacity) {
        return new ActorSummary(id, token, capacity);
    }
}
