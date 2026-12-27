package tomato_live.restaurant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "restaurants")
public class RestaurantEntity {
    @Id
    @Column(name = "id", nullable = false, length = 80)
    private String id;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    @Column(name = "latitude", nullable = false, precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", nullable = false, precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(name = "accepting_orders", nullable = false)
    private boolean acceptingOrders;

    protected RestaurantEntity() {
    }

    public RestaurantEntity(String id, String displayName, BigDecimal latitude,
                            BigDecimal longitude, boolean acceptingOrders) {
        this.id = id;
        this.displayName = displayName;
        this.latitude = latitude;
        this.longitude = longitude;
        this.acceptingOrders = acceptingOrders;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public BigDecimal getLatitude() {
        return latitude;
    }

    public BigDecimal getLongitude() {
        return longitude;
    }

    public boolean isAcceptingOrders() {
        return acceptingOrders;
    }

    public void setAcceptingOrders(boolean acceptingOrders) {
        this.acceptingOrders = acceptingOrders;
    }
}
