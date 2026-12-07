package br.com.fincore.account.api;

import br.com.fincore.account.domain.Account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
        UUID id,
        String currency,
        BigDecimal balance,
        String status,
        boolean eligibleForFinancialOperations,
        Instant createdAt,
        Instant updatedAt) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getId(),
                account.getCurrency(),
                account.getBalance(),
                account.getStatus().name(),
                account.isEligibleForFinancialOperations(),
                account.getCreatedAt(),
                account.getUpdatedAt());
    }
}
