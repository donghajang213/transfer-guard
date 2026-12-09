package com.dongha.transferguard.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import com.dongha.transferguard.common.BusinessException;

@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_username", nullable = false)
    private String ownerUsername;

    @Column(name = "account_number", nullable = false, unique = true)
    private String accountNumber;

    @Column(nullable = false)
    private long balance;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Account() {
    }

    public Long getId() { return id; }
    public String getOwnerUsername() { return ownerUsername; }
    public String getAccountNumber() { return accountNumber; }
    public long getBalance() { return balance; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void withdraw(long amount) {
        if (amount <= 0) {
            throw new BusinessException(400, "INVALID_AMOUNT", "금액은 0보다 커야 합니다");
        }
        if (balance < amount) {
            throw new BusinessException(422, "INSUFFICIENT_BALANCE", "잔액이 부족합니다");
        }
        balance -= amount;
    }

    public void deposit(long amount) {
        if (amount <= 0) {
            throw new BusinessException(400, "INVALID_AMOUNT", "금액은 0보다 커야 합니다");
        }
        balance += amount;
    }
}