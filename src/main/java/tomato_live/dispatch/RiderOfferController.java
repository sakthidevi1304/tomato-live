package tomato_live.dispatch;

import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders/{id}/offers")
public class RiderOfferController {
    private final RiderOfferService riderOfferService;

    public RiderOfferController(RiderOfferService riderOfferService) {
        this.riderOfferService = riderOfferService;
    }

    @GetMapping
    public OffersResponse getOffers(@PathVariable String id,
                                    @AuthenticationPrincipal Jwt jwt) {
        return riderOfferService.getOffers(id, jwt.getSubject());
    }

    @PostMapping("/{offerId}/accept")
    public OfferAcceptanceResponse acceptOffer(@PathVariable String id,
                                               @PathVariable UUID offerId,
                                               @AuthenticationPrincipal Jwt jwt) {
        return riderOfferService.acceptOffer(id, offerId, jwt.getSubject());
    }
}
