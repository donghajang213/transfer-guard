package com.dongha.transferguard.transfer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "transfers")
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "requested_by", nullable = false)
    private String requestedBy;

    @Column(name = "from_account_id", nullable = false)
    private Long fromAccountId;

    @Column(name = "to_account_id", nullable = false)
    private Long toAccountId;

    @Column(nullable = false)
    private long amount;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected Transfer() {
    }

    public Transfer(String idempotencyKey, String requestedBy,
                    Long fromAccountId, Long toAccountId, long amount) {
        this.idempotencyKey = idempotencyKey;
        this.requestedBy = requestedBy;
        this.fromAccountId = fromAccountId;
        this.toAccountId = toAccountId;
        this.amount = amount;
        this.createdAt = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    public boolean isSameRequest(Long fromAccountId, Long toAccountId, long amount) {
        return this.fromAccountId.equals(fromAccountId)
            && this.toAccountId.equals(toAccountId)
            && this.amount == amount;
    }

    public Long getId() { return id; }
    public Long getFromAccountId() { return fromAccountId; }
    public Long getToAccountId() { return toAccountId; }
    public long getAmount() { return amount; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
}