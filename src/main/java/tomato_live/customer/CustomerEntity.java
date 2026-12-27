package tomato_live.customer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "customers")
public class CustomerEntity {
    @Id
    @Column(name = "id", nullable = false, length = 80)
    private String id;

    @Column(name = "display_name", nullable = false, length = 160)
    private String displayName;

    protected CustomerEntity() {
    }

    public CustomerEntity(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String getId() {
        return id;
    }
}
