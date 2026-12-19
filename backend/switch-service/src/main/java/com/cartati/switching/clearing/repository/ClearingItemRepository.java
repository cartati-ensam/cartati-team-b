package com.cartati.switching.clearing.repository;

import com.cartati.switching.clearing.domain.ClearingItem;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClearingItemRepository extends JpaRepository<ClearingItem, Long> {
    List<ClearingItem> findByBatchId(UUID batchId);
}
