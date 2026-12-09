package com.dongha.transferguard.account;

public record AccountResponse(Long id, String accountNumber, long balance) {

    static AccountResponse from(Account account) {
        return new AccountResponse(
            account.getId(),
            AccountNumberMasker.mask(account.getAccountNumber()),
            account.getBalance()
        );
    }
}