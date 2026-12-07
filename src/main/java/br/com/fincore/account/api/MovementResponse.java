package br.com.fincore.account.api;

import java.math.BigDecimal;
import java.util.UUID;

public record MovementResponse(UUID commandId, String status, BigDecimal balance, String reason) {
}
