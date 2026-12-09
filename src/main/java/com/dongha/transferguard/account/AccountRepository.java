package com.dongha.transferguard.account;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long> {

    List<Account> findByOwnerUsernameOrderByIdAsc(String ownerUsername);

    Optional<Account> findByIdAndOwnerUsername(Long id, String ownerUsername);
}