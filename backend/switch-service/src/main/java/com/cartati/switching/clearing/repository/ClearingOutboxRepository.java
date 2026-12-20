package com.cartati.switching.clearing.repository;

import com.cartati.switching.clearing.domain.ClearingOutboxEvent;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClearingOutboxRepository extends JpaRepository<ClearingOutboxEvent, Long> {

    /** Filtré sur NOTRE type d'événement (la table peut être partagée). SKIP LOCKED : deux relais ne se marchent pas dessus. */
    @Query(value = "select * from outbox_events where published_at is null and event_type = 'clearing.file.ready' "
        + "order by id limit :limit for update skip locked", nativeQuery = true)
    List<ClearingOutboxEvent> lockPending(@Param("limit") int limit);
}
