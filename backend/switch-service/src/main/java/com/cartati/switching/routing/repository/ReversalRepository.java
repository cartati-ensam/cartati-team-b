package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.ReversalEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReversalRepository extends JpaRepository<ReversalEntity, UUID> {

    Optional<ReversalEntity> findByTransactionId(UUID transactionId);

    boolean existsByTransactionId(UUID transactionId);
}
