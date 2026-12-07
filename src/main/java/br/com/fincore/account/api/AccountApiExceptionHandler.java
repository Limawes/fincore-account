package br.com.fincore.account.api;

import br.com.fincore.account.domain.AccountNotFoundException;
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

    public record ApiError(String error) {
    }
}
