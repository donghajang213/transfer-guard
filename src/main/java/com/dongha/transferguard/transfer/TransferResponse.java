package com.dongha.transferguard.transfer;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public record TransferResponse(
    Long id, Long fromAccountId, Long toAccountId, long amount, OffsetDateTime createdAt
) {

    static TransferResponse from(Transfer transfer) {
        return new TransferResponse(
            transfer.getId(),
            transfer.getFromAccountId(),
            transfer.getToAccountId(),
            transfer.getAmount(),
            transfer.getCreatedAt().withOffsetSameInstant(ZoneOffset.ofHours(9))
        );
    }
}