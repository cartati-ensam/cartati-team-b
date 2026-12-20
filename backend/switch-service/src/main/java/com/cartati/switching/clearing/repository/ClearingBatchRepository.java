package com.cartati.switching.clearing.repository;

import com.cartati.switching.clearing.domain.ClearingBatch;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClearingBatchRepository extends JpaRepository<ClearingBatch, UUID> {
    Optional<ClearingBatch> findByClearingDate(LocalDate clearingDate);
}
