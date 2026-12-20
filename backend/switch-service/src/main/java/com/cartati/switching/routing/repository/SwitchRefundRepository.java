package com.cartati.switching.routing.repository;

import com.cartati.switching.routing.domain.RefundStatus;
import com.cartati.switching.routing.domain.SwitchRefundEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface SwitchRefundRepository extends JpaRepository<SwitchRefundEntity, UUID> {

    @Query(value = """
            SELECT COALESCE(SUM(amount_cents), 0)
              FROM switch_refunds
             WHERE transaction_id = :transactionId
               AND status = :status
            """, nativeQuery = true)
    long sumAmountByTransactionAndStatus(@Param("transactionId") UUID transactionId,
                                         @Param("status") String status);

    default long sumCompletedAmount(UUID transactionId) {
        return sumAmountByTransactionAndStatus(transactionId, RefundStatus.REMBOURSEE.name());
    }
}
