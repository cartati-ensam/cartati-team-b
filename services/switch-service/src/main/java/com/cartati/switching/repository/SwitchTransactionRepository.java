package com.cartati.switching.repository;

import com.cartati.switching.domain.SwitchTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SwitchTransactionRepository extends JpaRepository<SwitchTransactionEntity, UUID> {
}
