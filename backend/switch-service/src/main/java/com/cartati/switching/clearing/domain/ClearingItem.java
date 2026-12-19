package com.cartati.switching.clearing.domain;

import com.cartati.switching.clearing.service.ClearingLine;
import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "clearing_items")
public class ClearingItem {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID operationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, updatable = false)
    private ItemType itemType;

    @Column(name = "pan_masked", nullable = false, updatable = false)
    private String panMasked;

    @Column(name = "acquirer_id", nullable = false, updatable = false)
    private String acquirerId;

    @Column(name = "issuer_id", nullable = false, updatable = false)
    private String issuerId;

    @Column(name = "amount_cents", nullable = false, updatable = false)
    private long amountCents;

    protected ClearingItem() {}

    public ClearingItem(UUID batchId, ClearingLine line) {
        this.batchId = batchId;
        this.transactionId = line.transactionId();
        this.operationId = line.operationId();
        this.itemType = line.type();
        this.panMasked = line.maskedPan();
        this.acquirerId = line.acquirerId();
        this.issuerId = line.issuerId();
        this.amountCents = line.amountCents();
    }

    public UUID getTransactionId() { return transactionId; }
    public UUID getOperationId() { return operationId; }
    public ItemType getItemType() { return itemType; }
    public String getPanMasked() { return panMasked; }
    public String getAcquirerId() { return acquirerId; }
    public String getIssuerId() { return issuerId; }
    public long getAmountCents() { return amountCents; }
}
