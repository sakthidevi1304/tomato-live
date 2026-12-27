package tomato_live.dispatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

public record OfferAcceptanceResponse(
        @JsonProperty("offer_id") UUID offerId,
        @JsonProperty("order_id") UUID orderId,
        String status) {
}
