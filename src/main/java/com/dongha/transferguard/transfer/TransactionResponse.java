package com.dongha.transferguard.transfer;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public record TransactionResponse(
    Long transferId, String type, Long counterpartyAccountId, long amount, OffsetDateTime createdAt
) {

    static TransactionResponse of(Transfer transfer, Long myAccountId) {
        boolean sent = transfer.getFromAccountId().equals(myAccountId);
        return new TransactionResponse(
            transfer.getId(),
            sent ? "SENT" : "RECEIVED",
            sent ? transfer.getToAccountId() : transfer.getFromAccountId(),
            transfer.getAmount(),
            transfer.getCreatedAt().withOffsetSameInstant(ZoneOffset.ofHours(9))
        );
    }
}