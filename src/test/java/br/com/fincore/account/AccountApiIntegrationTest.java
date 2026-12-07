package br.com.fincore.account;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AccountApiIntegrationTest {

    private static final String JWT_SECRET = "integration-test-secret-with-at-least-32-characters";
    private static final UUID CUSTOMER_ID = UUID.fromString("ef897106-1b01-4ded-a5f7-af498339b950");

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", POSTGRES::getJdbcUrl);
        registry.add("DB_USERNAME", POSTGRES::getUsername);
        registry.add("DB_PASSWORD", POSTGRES::getPassword);
        registry.add("JWT_SECRET", () -> JWT_SECRET);
        registry.add("JWT_ISSUER", () -> "api-fincore");
        registry.add("JWT_AUDIENCE", () -> "fincore-api");
        registry.add("ACCOUNT_SUPPORTED_CURRENCIES", () -> "BRL,USD,EUR");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void clearAccounts() {
        jdbcTemplate.update("DELETE FROM account_commands");
        jdbcTemplate.update("DELETE FROM accounts");
    }

    @Test
    void opensAnActiveAccountWithZeroPersistedBalance() throws Exception {
        HttpResponse<String> response = send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID);

        assertEquals(201, response.statusCode());
        JsonNode account = objectMapper.readTree(response.body());
        assertEquals("ACTIVE", account.get("status").asText());
        assertEquals("BRL", account.get("currency").asText());
        assertEquals(0, new BigDecimal("0.0000").compareTo(account.get("balance").decimalValue()));

        HttpResponse<String> balance = send("GET",
                "/api/v1/accounts/" + account.get("id").asText() + "/balance",
                null, CUSTOMER_ID);
        assertEquals(200, balance.statusCode());
        JsonNode persistedBalance = objectMapper.readTree(balance.body());
        assertEquals(0, new BigDecimal("0.0000")
                .compareTo(persistedBalance.get("balance").decimalValue()));
        assertEquals("BRL", persistedBalance.get("currency").asText());
    }

    @Test
    void enforcesOneAccountPerCurrencyAndListsOnlyTheAuthenticatedCustomersAccounts() throws Exception {
        assertEquals(201, send("POST", "/api/v1/accounts", "{\"currency\":\"BRL\"}",
                CUSTOMER_ID).statusCode());
        assertEquals(409, send("POST", "/api/v1/accounts", "{\"currency\":\"brl\"}",
                CUSTOMER_ID).statusCode());
        assertEquals(201, send("POST", "/api/v1/accounts", "{\"currency\":\"USD\"}",
                CUSTOMER_ID).statusCode());

        UUID anotherCustomer = UUID.fromString("24e5813a-12f6-4602-b8cc-1de13e0fe80c");
        assertEquals(201, send("POST", "/api/v1/accounts", "{\"currency\":\"BRL\"}",
                anotherCustomer).statusCode());

        JsonNode ownAccounts = objectMapper.readTree(
                send("GET", "/api/v1/accounts", null, CUSTOMER_ID).body());
        assertEquals(2, ownAccounts.size());
        assertEquals(Set.of("BRL", "USD"), Set.copyOf(currencies(ownAccounts)));
        JsonNode otherAccounts = objectMapper.readTree(
                send("GET", "/api/v1/accounts", null, anotherCustomer).body());
        assertEquals(1, otherAccounts.size());
        assertEquals("BRL", otherAccounts.get(0).get("currency").asText());
    }

    @Test
    void hidesAnotherCustomersAccountAndBalance() throws Exception {
        JsonNode account = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(account.get("id").asText());
        UUID anotherCustomer = UUID.randomUUID();

        HttpResponse<String> accountResponse = send("GET",
                "/api/v1/accounts/" + accountId, null, anotherCustomer);
        HttpResponse<String> balanceResponse = send("GET",
                "/api/v1/accounts/" + accountId + "/balance", null, anotherCustomer);

        assertEquals(404, accountResponse.statusCode());
        assertEquals(404, balanceResponse.statusCode());
        assertFalse(accountResponse.body().contains(accountId.toString()));
        assertFalse(balanceResponse.body().contains(accountId.toString()));
    }

    @Test
    void rejectsUnsupportedCurrenciesAndUnauthenticatedRequests() throws Exception {
        assertEquals(400, send("POST", "/api/v1/accounts", "{\"currency\":\"JPY\"}",
                CUSTOMER_ID).statusCode());
        assertEquals(401, sendWithoutToken("GET", "/api/v1/accounts").statusCode());
    }

    @Test
    void onlyActiveAccountsAreMarkedEligibleForFinancialOperations() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());

        assertTrue(created.get("eligibleForFinancialOperations").asBoolean());
        for (String status : List.of("PENDING", "BLOCKED", "CLOSED")) {
            jdbcTemplate.update("UPDATE accounts SET status = ? WHERE id = ?", status, accountId);
            JsonNode account = objectMapper.readTree(send("GET",
                    "/api/v1/accounts/" + accountId, null, CUSTOMER_ID).body());
            assertEquals(status, account.get("status").asText());
            assertFalse(account.get("eligibleForFinancialOperations").asBoolean());
        }
    }

    @Test
    void transferTestFixtureCanPrepareBalanceWithoutAddingFundingApi() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());
        new AccountBalanceFixture(jdbcTemplate)
                .setInitialBalance(accountId, new BigDecimal("125.7500"));

        HttpResponse<String> balanceResponse = send("GET",
                "/api/v1/accounts/" + accountId + "/balance", null, CUSTOMER_ID);
        JsonNode balance = objectMapper.readTree(balanceResponse.body());
        assertEquals(0, new BigDecimal("125.7500").compareTo(balance.get("balance").decimalValue()));
        assertEquals("BRL", balance.get("currency").asText());
    }

    @Test
    void debitsAnActiveAccountAndRejectsInsufficientBalanceWithoutChangingIt() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());
        new AccountBalanceFixture(jdbcTemplate)
                .setInitialBalance(accountId, new BigDecimal("100.0000"));

        UUID commandId = UUID.randomUUID();
        HttpResponse<String> success = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + commandId
                        + "\",\"amount\":\"40.0000\",\"currency\":\"BRL\"}");
        assertEquals(200, success.statusCode());
        JsonNode applied = objectMapper.readTree(success.body());
        assertEquals("APPLIED", applied.get("status").asText());
        assertEquals(0, new BigDecimal("60.0000").compareTo(applied.get("balance").decimalValue()));

        HttpResponse<String> retry = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + commandId
                        + "\",\"amount\":\"40.0000\",\"currency\":\"BRL\"}");
        assertEquals(200, retry.statusCode());
        assertEquals(success.body(), retry.body());

        HttpResponse<String> rejected = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + UUID.randomUUID()
                        + "\",\"amount\":\"61.0000\",\"currency\":\"BRL\"}");
        assertEquals(422, rejected.statusCode());
        UUID rejectedCommandId = UUID.randomUUID();
        HttpResponse<String> rejectedFirst = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + rejectedCommandId
                        + "\",\"amount\":\"61.0000\",\"currency\":\"BRL\"}");
        assertEquals(422, rejectedFirst.statusCode());
        HttpResponse<String> rejectedRetry = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + rejectedCommandId
                        + "\",\"amount\":\"61.0000\",\"currency\":\"BRL\"}");
        assertEquals(422, rejectedRetry.statusCode());
        assertEquals(rejectedFirst.body(), rejectedRetry.body());

        HttpResponse<String> balance = send("GET",
                "/api/v1/accounts/" + accountId + "/balance", null, CUSTOMER_ID);
        JsonNode persisted = objectMapper.readTree(balance.body());
        assertEquals(0, new BigDecimal("60.0000").compareTo(persisted.get("balance").decimalValue()));
    }

    @Test
    void creditsAndRejectsReusedCommandIdWithDifferentPayload() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());
        UUID commandId = UUID.randomUUID();

        HttpResponse<String> credit = sendService("POST",
                "/api/v1/accounts/" + accountId + "/credit",
                "{\"commandId\":\"" + commandId
                        + "\",\"amount\":\"25.5000\",\"currency\":\"BRL\"}");
        assertEquals(200, credit.statusCode());
        JsonNode applied = objectMapper.readTree(credit.body());
        assertEquals("APPLIED", applied.get("status").asText());
        assertEquals(0, new BigDecimal("25.5000").compareTo(applied.get("balance").decimalValue()));

        HttpResponse<String> retry = sendService("POST",
                "/api/v1/accounts/" + accountId + "/credit",
                "{\"commandId\":\"" + commandId
                        + "\",\"amount\":\"25.5000\",\"currency\":\"BRL\"}");
        assertEquals(200, retry.statusCode());
        assertEquals(credit.body(), retry.body());

        HttpResponse<String> conflict = sendService("POST",
                "/api/v1/accounts/" + accountId + "/credit",
                "{\"commandId\":\"" + commandId
                        + "\",\"amount\":\"26.5000\",\"currency\":\"BRL\"}");
        assertEquals(409, conflict.statusCode());
    }

    @Test
    void rejectsInactiveCurrencyMismatchAndInvalidPrecisionWithoutChangingBalance() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());
        new AccountBalanceFixture(jdbcTemplate)
                .setInitialBalance(accountId, new BigDecimal("100.0000"));

        HttpResponse<String> mismatch = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + UUID.randomUUID()
                        + "\",\"amount\":\"10.0000\",\"currency\":\"USD\"}");
        assertEquals(422, mismatch.statusCode());

        HttpResponse<String> invalidPrecision = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + UUID.randomUUID()
                        + "\",\"amount\":\"10.00001\",\"currency\":\"BRL\"}");
        assertEquals(422, invalidPrecision.statusCode());

        jdbcTemplate.update("UPDATE accounts SET status = 'BLOCKED' WHERE id = ?", accountId);
        HttpResponse<String> inactive = sendService("POST",
                "/api/v1/accounts/" + accountId + "/debit",
                "{\"commandId\":\"" + UUID.randomUUID()
                        + "\",\"amount\":\"10.0000\",\"currency\":\"BRL\"}");
        assertEquals(422, inactive.statusCode());

        JsonNode balance = objectMapper.readTree(send("GET",
                "/api/v1/accounts/" + accountId + "/balance", null, CUSTOMER_ID).body());
        assertEquals(0, new BigDecimal("100.0000").compareTo(balance.get("balance").decimalValue()));
    }

    @Test
    void concurrentDebitsCannotOverdrawAnAccount() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());
        new AccountBalanceFixture(jdbcTemplate)
                .setInitialBalance(accountId, new BigDecimal("50.0000"));

        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> requests = new ArrayList<>();
            for (int index = 0; index < 10; index++) {
                requests.add(() -> sendService("POST",
                        "/api/v1/accounts/" + accountId + "/debit",
                        "{\"commandId\":\"" + UUID.randomUUID()
                                + "\",\"amount\":\"10.0000\",\"currency\":\"BRL\"}")
                        .statusCode());
            }
            List<Future<Integer>> futures = executor.invokeAll(requests);
            int successCount = 0;
            for (Future<Integer> future : futures) {
                if (future.get() == 200) {
                    successCount++;
                }
            }
            assertEquals(5, successCount);
        } finally {
            executor.shutdown();
        }

        JsonNode balance = objectMapper.readTree(send("GET",
                "/api/v1/accounts/" + accountId + "/balance", null, CUSTOMER_ID).body());
        assertEquals(0, new BigDecimal("0.0000").compareTo(balance.get("balance").decimalValue()));
    }

    @Test
    void concurrentRetriesOfTheSameCommandApplyTheBalanceEffectOnce() throws Exception {
        JsonNode created = objectMapper.readTree(send("POST", "/api/v1/accounts",
                "{\"currency\":\"BRL\"}", CUSTOMER_ID).body());
        UUID accountId = UUID.fromString(created.get("id").asText());
        new AccountBalanceFixture(jdbcTemplate)
                .setInitialBalance(accountId, new BigDecimal("50.0000"));
        UUID commandId = UUID.randomUUID();

        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            Callable<Integer> request = () -> sendService("POST",
                    "/api/v1/accounts/" + accountId + "/debit",
                    "{\"commandId\":\"" + commandId
                            + "\",\"amount\":\"10.0000\",\"currency\":\"BRL\"}")
                    .statusCode();
            List<Future<Integer>> futures = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                futures.add(executor.submit(request));
            }
            int successCount = 0;
            for (Future<Integer> future : futures) {
                if (future.get() == 200) {
                    successCount++;
                }
            }
            assertEquals(8, successCount);
        } finally {
            executor.shutdown();
        }

        JsonNode balance = objectMapper.readTree(send("GET",
                "/api/v1/accounts/" + accountId + "/balance", null, CUSTOMER_ID).body());
        assertEquals(0, new BigDecimal("40.0000").compareTo(balance.get("balance").decimalValue()));
    }

    @Test
    void rejectsExpiredAndWrongAudienceTokens() throws Exception {
        String expired = token(CUSTOMER_ID, "fincore-api", Instant.now().minus(1, ChronoUnit.MINUTES));
        String wrongAudience = token(CUSTOMER_ID, "another-api", Instant.now().plus(1, ChronoUnit.HOURS));
        String adminToken = token(CUSTOMER_ID, "fincore-api",
                Instant.now().plus(1, ChronoUnit.HOURS), "ADMIN");

        for (String invalidToken : List.of(expired, wrongAudience, adminToken)) {
            HttpResponse<String> response = sendWithToken("GET", "/api/v1/accounts", null, invalidToken);
            assertEquals(401, response.statusCode());
            assertFalse(response.body().contains(invalidToken));
            assertFalse(response.body().contains("JWT"));
        }
    }

    private HttpResponse<String> send(String method, String path, String body,
                                      UUID customerId) throws Exception {
        return sendWithToken(method, path, body, token(customerId));
    }

    private HttpResponse<String> sendService(String method, String path, String body) throws Exception {
        String token = JWT.create()
                .withIssuer("api-fincore")
                .withAudience("fincore-api")
                .withSubject("integration-test-service")
                .withClaim("role", "SERVICE")
                .withExpiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .sign(Algorithm.HMAC256(JWT_SECRET));
        return sendWithToken(method, path, body, token);
    }

    private HttpResponse<String> sendWithToken(String method, String path, String body,
                                               String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/fincore" + path))
                .header("Authorization", "Bearer " + token);
        if (body != null) {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String token(UUID customerId) {
        return token(customerId, "fincore-api", Instant.now().plus(1, ChronoUnit.HOURS));
    }

    private String token(UUID customerId, String audience, Instant expiresAt) {
        return token(customerId, audience, expiresAt, "USER");
    }

    private String token(UUID customerId, String audience, Instant expiresAt, String role) {
        return JWT.create()
                .withIssuer("api-fincore")
                .withAudience(audience)
                .withSubject("integration-test-user")
                .withClaim("customerId", customerId.toString())
                .withClaim("role", role)
                .withExpiresAt(expiresAt)
                .sign(Algorithm.HMAC256(JWT_SECRET));
    }

    private HttpResponse<String> sendWithoutToken(String method, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/fincore" + path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private List<String> currencies(JsonNode accounts) {
        List<String> currencies = new ArrayList<>();
        accounts.forEach(account -> currencies.add(account.get("currency").asText()));
        return currencies;
    }
}
