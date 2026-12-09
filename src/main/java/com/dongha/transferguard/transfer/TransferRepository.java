package com.dongha.transferguard.transfer;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TransferRepository extends JpaRepository<Transfer, Long> {

    Optional<Transfer> findByRequestedByAndIdempotencyKey(String requestedBy, String idempotencyKey);

    @Query("""
        select coalesce(sum(t.amount), 0)
        from Transfer t
        where t.fromAccountId = :accountId and t.createdAt >= :since
        """)
    long sumSentSince(@Param("accountId") Long accountId, @Param("since") OffsetDateTime since);
}