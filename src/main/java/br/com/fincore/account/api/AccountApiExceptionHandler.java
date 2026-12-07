package br.com.fincore.account.api;

import br.com.fincore.account.domain.AccountNotFoundException;
import br.com.fincore.account.domain.CommandConflictException;
import br.com.fincore.account.domain.MovementRejectedException;
import br.com.fincore.account.domain.UnsupportedCurrencyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AccountApiExceptionHandler {

    @ExceptionHandler(AccountNotFoundException.class)
    ResponseEntity<ApiError> accountNotFound(AccountNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("Account not found"));
    }

    @ExceptionHandler(UnsupportedCurrencyException.class)
    ResponseEntity<ApiError> unsupportedCurrency(UnsupportedCurrencyException exception) {
        return ResponseEntity.badRequest().body(new ApiError("Unsupported currency"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> duplicateAccount(DataIntegrityViolationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("An account already exists for this currency"));
    }

    @ExceptionHandler(CommandConflictException.class)
    ResponseEntity<ApiError> commandConflict(CommandConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("Command ID reused with a different payload"));
    }

    @ExceptionHandler(MovementRejectedException.class)
    ResponseEntity<MovementError> movementRejected(MovementRejectedException exception) {
        return ResponseEntity.unprocessableEntity()
                .body(new MovementError("REJECTED", exception.getReason(),
                        exception.getBalance()));
    }

    public record MovementError(String status, String reason, java.math.BigDecimal balance) {
    }

    public record ApiError(String error) {
    }
}
