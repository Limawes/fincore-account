package br.com.fincore.account.domain;

import java.math.BigDecimal;

public class MovementRejectedException extends RuntimeException {
    private final String reason;
    private final BigDecimal balance;

    public MovementRejectedException(String reason, BigDecimal balance) {
        super(reason);
        this.reason = reason;
        this.balance = balance;
    }

    public String getReason() {
        return reason;
    }

    public BigDecimal getBalance() {
        return balance;
    }
}
