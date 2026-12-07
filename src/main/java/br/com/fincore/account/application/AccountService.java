package br.com.fincore.account.application;

import br.com.fincore.account.domain.Account;
import br.com.fincore.account.domain.AccountNotFoundException;
import br.com.fincore.account.domain.CommandConflictException;
import br.com.fincore.account.domain.MovementRejectedException;
import br.com.fincore.account.domain.UnsupportedCurrencyException;
import br.com.fincore.account.persistence.AccountRepository;
import br.com.fincore.account.api.MovementRequest;
import br.com.fincore.account.api.MovementResponse;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AccountService {

    private final AccountRepository repository;
    private final JdbcTemplate jdbcTemplate;
    private final Set<String> supportedCurrencies;

    public AccountService(AccountRepository repository,
                          JdbcTemplate jdbcTemplate,
                          @Value("${account.supported-currencies}") String supportedCurrencies) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
        this.supportedCurrencies = Arrays.stream(supportedCurrencies.split(","))
                .map(String::trim)
                .map(currency -> currency.toUpperCase(Locale.ROOT))
                .filter(currency -> !currency.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        if (this.supportedCurrencies.isEmpty()
                || this.supportedCurrencies.stream().anyMatch(currency -> !currency.matches("[A-Z]{3}"))) {
            throw new IllegalArgumentException("Configure one or more three-letter account currencies");
        }
    }

    @Transactional
    public Account open(UUID customerId, String requestedCurrency) {
        String currency = requestedCurrency.trim().toUpperCase(Locale.ROOT);
        if (!supportedCurrencies.contains(currency)) {
            throw new UnsupportedCurrencyException(currency);
        }
        return repository.save(Account.open(customerId, currency));
    }

    @Transactional(readOnly = true)
    public List<Account> findAllForCustomer(UUID customerId) {
        return repository.findAllByCustomerIdOrderByCreatedAtAsc(customerId);
    }

    @Transactional(readOnly = true)
    public Account findForCustomer(UUID accountId, UUID customerId) {
        return repository.findByIdAndCustomerId(accountId, customerId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
    }

    @Transactional
    public MovementResponse debit(UUID accountId, MovementRequest request) {
        return move(accountId, "DEBIT", request);
    }

    @Transactional
    public MovementResponse credit(UUID accountId, MovementRequest request) {
        return move(accountId, "CREDIT", request);
    }

    private MovementResponse move(UUID accountId, String operation, MovementRequest request) {
        String payloadHash = payloadHash(operation, accountId, request);
        Optional<CommandRecord> existingBeforeLock = findCommand(request.commandId());
        if (existingBeforeLock.isPresent()) {
            return replay(existingBeforeLock.get(), operation, accountId, payloadHash, request.commandId());
        }

        Account account = repository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));

        Optional<CommandRecord> existingAfterLock = findCommand(request.commandId());
        if (existingAfterLock.isPresent()) {
            return replay(existingAfterLock.get(), operation, accountId, payloadHash, request.commandId());
        }

        if (!validAmount(request.amount())) {
            return reject(request.commandId(), operation, accountId, payloadHash,
                    "INVALID_AMOUNT", account.getBalance());
        }

        if (!account.isEligibleForFinancialOperations()) {
            return reject(request.commandId(), operation, accountId,
                    payloadHash, "INACTIVE_ACCOUNT", account.getBalance());
        }
        if (!account.getCurrency().equals(request.currency().trim().toUpperCase(Locale.ROOT))) {
            return reject(request.commandId(), operation, accountId,
                    payloadHash, "CURRENCY_MISMATCH", account.getBalance());
        }
        if ("DEBIT".equals(operation)
                && account.getBalance().compareTo(request.amount()) < 0) {
            return reject(request.commandId(), operation, accountId,
                    payloadHash, "INSUFFICIENT_BALANCE", account.getBalance());
        }
        if ("CREDIT".equals(operation)) {
            BigDecimal creditedBalance = account.getBalance().add(request.amount());
            if (integerDigits(creditedBalance) > 15) {
                return reject(request.commandId(), operation, accountId,
                        payloadHash, "BALANCE_OVERFLOW", account.getBalance());
            }
        }

        if ("DEBIT".equals(operation)) {
            account.debit(request.amount());
        } else {
            account.credit(request.amount());
        }
        repository.save(account);

        jdbcTemplate.update(
                "INSERT INTO account_commands "
                        + "(command_id, operation, account_id, payload_hash, result_status, "
                        + "result_balance, reason, created_at) "
                        + "VALUES (?, ?, ?, ?, 'APPLIED', ?, NULL, ?)",
                request.commandId(), operation, accountId, payloadHash,
                        account.getBalance(), Timestamp.from(Instant.now()));

        return new MovementResponse(request.commandId(), "APPLIED", account.getBalance(), null);
    }

    private MovementResponse reject(UUID commandId, String operation, UUID accountId,
                                    String payloadHash, String reason, BigDecimal balance) {
        jdbcTemplate.update(
                "INSERT INTO account_commands "
                        + "(command_id, operation, account_id, payload_hash, result_status, "
                        + "result_balance, reason, created_at) "
                        + "VALUES (?, ?, ?, ?, 'REJECTED', ?, ?, ?)",
                        commandId, operation, accountId, payloadHash, balance, reason,
                        Timestamp.from(Instant.now()));
        return new MovementResponse(commandId, "REJECTED", balance, reason);
    }

    private boolean validAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            return false;
        }
        BigDecimal normalized = amount.stripTrailingZeros();
        return normalized.scale() <= 4 && integerDigits(normalized) <= 15;
    }

    private int integerDigits(BigDecimal amount) {
        String plain = amount.stripTrailingZeros().toPlainString();
        int decimalPoint = plain.indexOf('.');
        String integerPart = decimalPoint < 0 ? plain : plain.substring(0, decimalPoint);
        return integerPart.startsWith("-")
                ? integerPart.substring(1).replaceFirst("^0+", "").length()
                : integerPart.replaceFirst("^0+", "").length();
    }

    private Optional<CommandRecord> findCommand(UUID commandId) {
        try {
            return Optional.of(jdbcTemplate.queryForObject(
                    "SELECT operation, account_id, payload_hash, result_status, result_balance, reason "
                            + "FROM account_commands WHERE command_id = ?",
                    (rs, rowNum) -> new CommandRecord(
                            rs.getString("operation"),
                            rs.getObject("account_id", UUID.class),
                            rs.getString("payload_hash"),
                            rs.getString("result_status"),
                            rs.getBigDecimal("result_balance"),
                            rs.getString("reason")),
                    commandId));
        } catch (EmptyResultDataAccessException ignored) {
            return Optional.empty();
        }
    }

    private MovementResponse replay(CommandRecord existing, String operation, UUID accountId,
                                    String payloadHash, UUID commandId) {
        if (!existing.payloadHash().equals(payloadHash)
                || !existing.operation().equals(operation)
                || !existing.accountId().equals(accountId)) {
            throw new CommandConflictException(commandId);
        }
        if ("REJECTED".equals(existing.resultStatus())) {
            return new MovementResponse(commandId, "REJECTED",
                    existing.resultBalance(), existing.reason());
        }
        return new MovementResponse(commandId, "APPLIED",
                existing.resultBalance(), null);
    }

    private String payloadHash(String operation, UUID accountId, MovementRequest request) {
        String currency = request.currency() == null ? ""
                : request.currency().trim().toUpperCase(Locale.ROOT);
        String amount = request.amount() == null ? ""
                : request.amount().stripTrailingZeros().toPlainString();
        String canonical = operation + "|" + accountId + "|" + request.commandId() + "|"
                + amount + "|" + currency;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private record CommandRecord(String operation, UUID accountId, String payloadHash,
                                 String resultStatus, BigDecimal resultBalance, String reason) {
    }
}
