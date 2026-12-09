package com.dongha.transferguard.transfer;

import com.dongha.transferguard.account.AccountRepository;
import com.dongha.transferguard.common.BusinessException;
import java.security.Principal;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TransactionController {

    private static final int MAX_ITEMS = 50;

    private final AccountRepository accounts;
    private final TransferRepository transfers;

    public TransactionController(AccountRepository accounts, TransferRepository transfers) {
        this.accounts = accounts;
        this.transfers = transfers;
    }

    @GetMapping("/api/accounts/{id}/transactions")
    public List<TransactionResponse> history(@PathVariable Long id, Principal principal) {
        accounts.findByIdAndOwnerUsername(id, principal.getName())
            .orElseThrow(() -> new BusinessException(404, "ACCOUNT_NOT_FOUND", "계좌를 찾을 수 없습니다"));

        return transfers.findHistory(id, PageRequest.of(0, MAX_ITEMS)).stream()
            .map(transfer -> TransactionResponse.of(transfer, id))
            .toList();
    }
}