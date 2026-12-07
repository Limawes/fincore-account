package br.com.fincore.account.api;

import br.com.fincore.account.application.AccountService;
import br.com.fincore.account.domain.Account;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountResponse open(@AuthenticationPrincipal UUID customerId,
                                @Valid @RequestBody CreateAccountRequest request) {
        return AccountResponse.from(service.open(customerId, request.currency()));
    }

    @GetMapping
    public List<AccountResponse> list(@AuthenticationPrincipal UUID customerId) {
        return service.findAllForCustomer(customerId).stream()
                .map(AccountResponse::from)
                .toList();
    }

    @GetMapping("/{accountId}")
    public AccountResponse get(@AuthenticationPrincipal UUID customerId,
                               @PathVariable UUID accountId) {
        return AccountResponse.from(service.findForCustomer(accountId, customerId));
    }

    @GetMapping("/{accountId}/balance")
    public BalanceResponse balance(@AuthenticationPrincipal UUID customerId,
                                   @PathVariable UUID accountId) {
        Account account = service.findForCustomer(accountId, customerId);
        return BalanceResponse.from(account);
    }

    @PostMapping("/{accountId}/debit")
    public ResponseEntity<MovementResponse> debit(@PathVariable UUID accountId,
                                                   @Valid @RequestBody MovementRequest request) {
        MovementResponse response = service.debit(accountId, request);
        return "REJECTED".equals(response.status())
                ? ResponseEntity.unprocessableEntity().body(response)
                : ResponseEntity.ok(response);
    }

    @PostMapping("/{accountId}/credit")
    public ResponseEntity<MovementResponse> credit(@PathVariable UUID accountId,
                                                    @Valid @RequestBody MovementRequest request) {
        MovementResponse response = service.credit(accountId, request);
        return "REJECTED".equals(response.status())
                ? ResponseEntity.unprocessableEntity().body(response)
                : ResponseEntity.ok(response);
    }
}
