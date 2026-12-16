package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.SwitchTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SwitchTransactionRepository extends JpaRepository<SwitchTransactionEntity, UUID> {
}
