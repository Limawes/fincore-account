package br.com.fincore.account.application;

import br.com.fincore.account.domain.Account;
import br.com.fincore.account.domain.AccountNotFoundException;
import br.com.fincore.account.domain.UnsupportedCurrencyException;
import br.com.fincore.account.persistence.AccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AccountService {

    private final AccountRepository repository;
    private final Set<String> supportedCurrencies;

    public AccountService(AccountRepository repository,
                          @Value("${account.supported-currencies}") String supportedCurrencies) {
        this.repository = repository;
        this.supportedCurrencies = Arrays.stream(supportedCurrencies.split(","))
                .map(String::trim)
                .map(currency -> currency.toUpperCase(Locale.ROOT))
                .filter(currency -> !currency.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        if (this.supportedCurrencies.isEmpty()
                || this.supportedCurrencies.stream().anyMatch(currency -> !currency.matches("[A-Z]{3}"))) {
            throw new IllegalArgumentException("Configure one or more three-letter account currencies");
        }
    }

    @Transactional
    public Account open(UUID customerId, String requestedCurrency) {
        String currency = requestedCurrency.trim().toUpperCase(Locale.ROOT);
        if (!supportedCurrencies.contains(currency)) {
            throw new UnsupportedCurrencyException(currency);
        }
        return repository.save(Account.open(customerId, currency));
    }

    @Transactional(readOnly = true)
    public List<Account> findAllForCustomer(UUID customerId) {
        return repository.findAllByCustomerIdOrderByCreatedAtAsc(customerId);
    }

    @Transactional(readOnly = true)
    public Account findForCustomer(UUID accountId, UUID customerId) {
        return repository.findByIdAndCustomerId(accountId, customerId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }
}
