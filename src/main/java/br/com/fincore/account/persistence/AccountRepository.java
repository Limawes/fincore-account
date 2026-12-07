package br.com.fincore.account.persistence;

import br.com.fincore.account.domain.Account;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {
    List<Account> findAllByCustomerIdOrderByCreatedAtAsc(UUID customerId);
    Optional<Account> findByIdAndCustomerId(UUID id, UUID customerId);
}
