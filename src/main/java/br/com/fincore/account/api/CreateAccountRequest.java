package br.com.fincore.account.api;

import jakarta.validation.constraints.NotBlank;

public record CreateAccountRequest(
        @NotBlank String currency) {
}
