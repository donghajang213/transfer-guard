package com.dongha.transferguard.transfer;

import com.dongha.transferguard.account.Account;
import com.dongha.transferguard.account.AccountRepository;
import com.dongha.transferguard.audit.AuditLog;
import com.dongha.transferguard.audit.AuditLogRepository;
import com.dongha.transferguard.audit.AuditLogger;
import com.dongha.transferguard.common.BusinessException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransferService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final AuditLogRepository auditLogs;
    private final AuditLogger auditLogger;
    private final long perTransferLimit;
    private final long dailyLimit;

    public TransferService(AccountRepository accounts,
                           TransferRepository transfers,
                           AuditLogRepository auditLogs,
                           AuditLogger auditLogger,
                           @Value("${app.transfer.per-transfer-limit}") long perTransferLimit,
                           @Value("${app.transfer.daily-limit}") long dailyLimit) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.auditLogs = auditLogs;
        this.auditLogger = auditLogger;
        this.perTransferLimit = perTransferLimit;
        this.dailyLimit = dailyLimit;
    }

    @Transactional
    public Transfer transfer(String username, String idempotencyKey, TransferRequest request) {
        Long fromId = request.fromAccountId();
        Long toId = request.toAccountId();
        long amount = request.amount();

        // 1. 같은 키로 이미 처리한 송금이면 처음 결과를 돌려준다
        Optional<Transfer> previous = transfers.findByRequestedByAndIdempotencyKey(username, idempotencyKey);
        if (previous.isPresent()) {
            if (!previous.get().isSameRequest(fromId, toId, amount)) {
                throw reject(username, request, 409, "IDEMPOTENCY_KEY_REUSED",
                    "같은 Idempotency-Key로 다른 송금을 요청했습니다");
            }
            return previous.get();
        }

        // 2. 같은 계좌, 1회 한도
        if (fromId.equals(toId)) {
            throw reject(username, request, 400, "SAME_ACCOUNT", "같은 계좌로는 송금할 수 없습니다");
        }
        if (amount > perTransferLimit) {
            throw reject(username, request, 422, "PER_TRANSFER_LIMIT_EXCEEDED", "1회 송금 한도를 넘었습니다");
        }

        // 3. 두 계좌를 id가 작은 쪽부터 잠근다 (데드락 방지)
        Account first = lock(Math.min(fromId, toId), username, request);
        Account second = lock(Math.max(fromId, toId), username, request);
        Account from = first.getId().equals(fromId) ? first : second;
        Account to = from == first ? second : first;

        // 4. 보내는 계좌는 내 계좌여야 한다 (남의 계좌도 404)
        if (!from.getOwnerUsername().equals(username)) {
            throw reject(username, request, 404, "ACCOUNT_NOT_FOUND", "계좌를 찾을 수 없습니다");
        }

        // 5. 1일 한도, 잔액
        OffsetDateTime startOfToday = LocalDate.now(KST).atStartOfDay(KST).toOffsetDateTime();
        long sentToday = transfers.sumSentSince(fromId, startOfToday);
        if (sentToday + amount > dailyLimit) {
            throw reject(username, request, 422, "DAILY_LIMIT_EXCEEDED", "1일 송금 한도를 넘었습니다");
        }
        if (from.getBalance() < amount) {
            throw reject(username, request, 422, "INSUFFICIENT_BALANCE", "잔액이 부족합니다");
        }

        // 6. 출금, 입금, 기록을 한 트랜잭션으로
        from.withdraw(amount);
        to.deposit(amount);
        Transfer saved = transfers.save(new Transfer(idempotencyKey, username, fromId, toId, amount));
        auditLogs.save(new AuditLog(username, "TRANSFER_SUCCESS",
            "transferId=%d from=%d to=%d amount=%d".formatted(saved.getId(), fromId, toId, amount)));
        return saved;
    }

    private Account lock(Long accountId, String username, TransferRequest request) {
        return accounts.findByIdForUpdate(accountId)
            .orElseThrow(() -> reject(username, request, 404, "ACCOUNT_NOT_FOUND", "계좌를 찾을 수 없습니다"));
    }

    private BusinessException reject(String username, TransferRequest request,
                                      int status, String code, String message) {
        auditLogger.recordRejected(username, "code=%s from=%d to=%d amount=%d".formatted(
            code, request.fromAccountId(), request.toAccountId(), request.amount()));
        return new BusinessException(status, code, message);
    }
}