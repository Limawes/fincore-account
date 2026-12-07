# FinCore Account

Account owns Customer accounts, account status, currency, and persisted balances.
It is a standalone Spring Boot service backed by PostgreSQL.

## Run and test

Requires Java 21, Maven, and Docker (for PostgreSQL Testcontainers).

```bash
mvn test
```

Configure the service with `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, and
`JWT_SECRET`. `JWT_ISSUER` defaults to `api-fincore` and `JWT_AUDIENCE` defaults
to `fincore-api`; these values and the signing secret must match the Auth
service. `ACCOUNT_SUPPORTED_CURRENCIES` is a comma-separated list of ISO-style
three-letter currency codes; it defaults to `BRL,USD,EUR`.

## Account API

All endpoints are prefixed with `/fincore` and require a signed Bearer JWT
containing a subject, role, and UUID `customerId` claim. Signature, issuer,
audience, and expiry are validated.

- `POST /api/v1/accounts` with `{"currency":"BRL"}` opens an ACTIVE account
  with a zero balance. A Customer may have only one account per configured
  currency.
- `GET /api/v1/accounts` lists only the authenticated Customer's accounts.
- `GET /api/v1/accounts/{accountId}` reads an account owned by the Customer.
- `GET /api/v1/accounts/{accountId}/balance` returns persisted balance and
  currency values.
- `POST /api/v1/accounts/{accountId}/debit` applies a service-authenticated,
  idempotent debit. `POST /api/v1/accounts/{accountId}/credit` applies the
  corresponding credit command. Both require a bearer JWT with role `SERVICE`
  and a JSON body containing `commandId`, `amount`, and `currency`.

Only ACTIVE accounts are marked eligible for financial operations. Account
state changes and financial operations are outside this API slice. There is no
production endpoint for funding or changing an account balance; integration
tests use a test-only fixture to prepare balances for future transfer tests.
