package br.com.fincore.account.api;

import br.com.fincore.account.domain.Account;

import java.math.BigDecimal;
import java.util.UUID;

public record BalanceResponse(
        UUID accountId,
        BigDecimal balance,
        String currency) {

    public static BalanceResponse from(Account account) {
        return new BalanceResponse(account.getId(), account.getBalance(), account.getCurrency());
    }
}
