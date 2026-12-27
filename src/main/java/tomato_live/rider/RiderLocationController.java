package tomato_live.rider;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders/{id}/location")
public class RiderLocationController {
    private final RiderLocationService locationService;

    public RiderLocationController(RiderLocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping
    public RiderLocationResponse updateLocation(@PathVariable String id,
                                                @Valid @RequestBody RiderLocationRequest request,
                                                @AuthenticationPrincipal Jwt jwt) {
        boolean administrator = jwt.getClaimAsStringList("roles").contains("ADMIN");
        return locationService.updateLocation(id, jwt.getSubject(), administrator, request);
    }
}
