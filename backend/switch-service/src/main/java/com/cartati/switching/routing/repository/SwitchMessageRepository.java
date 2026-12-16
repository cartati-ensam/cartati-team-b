package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.SwitchMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SwitchMessageRepository extends JpaRepository<SwitchMessageEntity, UUID> {

    List<SwitchMessageEntity> findByTransactionIdOrderByCreatedAtAsc(UUID transactionId);
}
