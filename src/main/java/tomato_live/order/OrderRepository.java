package tomato_live.order;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {

    @Query("select o.id from OrderEntity o where o.riderId = :riderId "
            + "and o.status not in :terminalStatuses")
    List<UUID> findActiveOrderIdsByRiderId(@Param("riderId") String riderId,
                                           @Param("terminalStatuses") Collection<OrderStatus> terminalStatuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderEntity o where o.id = :id")
    Optional<OrderEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query("select distinct o from OrderEntity o left join fetch o.items where o.id = :id")
    Optional<OrderEntity> findDetailedById(@Param("id") UUID id);
}
