package tomato_live.payment;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PaymentWebhookResponse(
        @JsonProperty("event_id") String eventId,
        boolean duplicate,
        String status) {
}
