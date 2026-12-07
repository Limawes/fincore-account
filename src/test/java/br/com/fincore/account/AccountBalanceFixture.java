package br.com.fincore.account;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

final class AccountBalanceFixture {

    private final JdbcTemplate jdbcTemplate;

    AccountBalanceFixture(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    void setInitialBalance(UUID accountId, BigDecimal balance) {
        int updated = jdbcTemplate.update(
                "UPDATE accounts SET balance = ? WHERE id = ?", balance, accountId);
        if (updated != 1) {
            throw new IllegalArgumentException("Account does not exist: " + accountId);
        }
    }
}
