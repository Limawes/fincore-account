package br.com.fincore.account.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record MovementRequest(
        @NotNull UUID commandId,
        @NotNull BigDecimal amount,
        @NotBlank String currency) {
}
