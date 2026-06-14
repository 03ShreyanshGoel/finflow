# FinFlow — Event-Driven Digital Wallet Platform

FinFlow is a backend-only (no UI) event-driven digital wallet platform built as a Spring Boot microservices system, providing user registration/KYC, double-entry-ledger wallets, P2P transfers, bank top-ups/withdrawals, and Kafka-driven notifications behind a single API gateway.

## Architecture

```mermaid
graph TB
    Client(["Client"])

    GW["api-gateway :8080"]

    subgraph Services
        US["user-service :8081"]
        WS["wallet-service :8082"]
        PS["payment-service :8083"]
        NS["notification-service :8084"]
    end

    subgraph Databases
        PGUSERS[("postgres-users :5434")]
        PGWALLET[("postgres-wallet :5433")]
        PGPAYMENT[("postgres-payment :5435")]
        PGNOTIF[("postgres-notification :5436")]
    end

    KAFKA{{"kafka :9092"}}

    Client -->|"/auth/**, /users/**"| GW
    Client -->|"/wallets/**"| GW
    Client -->|"/payments/**"| GW
    Client -->|"/notifications/**"| GW

    GW -->|"/auth/**, /users/**"| US
    GW -->|"/wallets/**"| WS
    GW -->|"/payments/**"| PS
    GW -->|"/notifications/**"| NS

    US --- PGUSERS
    WS --- PGWALLET
    PS --- PGPAYMENT
    NS --- PGNOTIF

    US -.->|"POST /internal/wallets (create wallet on register)"| WS
    WS -.->|"GET /internal/users/{id} (KYC + name lookup)"| US
    PS -.->|"GET /internal/users/{id} (KYC check)"| US
    PS -.->|"POST /internal/wallets/credit, /internal/wallets/debit"| WS

    WS -->|"finflow.transfer.completed\nfinflow.payment.completed"| KAFKA
    PS -->|"finflow.payment.failed"| KAFKA
    KAFKA -->|"finflow.transfer.completed\nfinflow.payment.completed\nfinflow.payment.failed"| NS
    NS -.->|"finflow.notification.dlq (on consumer failure, no consumer)"| KAFKA
```

Every external request enters through **api-gateway** (Spring Cloud Gateway), which performs JWT authentication, header sanitization, internal-path blocking, and rate limiting before routing to the four downstream services based on path prefix. Each service owns its own PostgreSQL database (database-per-service) and communicates synchronously over plain REST for cross-service reads (e.g. KYC checks, wallet creation, credit/debit) via `/internal/**` endpoints protected by a shared `X-Internal-Key`. Money-movement events (`finflow.transfer.completed`, `finflow.payment.completed`, `finflow.payment.failed`) are written to each service's own `outbox_events` table inside the same database transaction as the business write, then asynchronously published to Kafka by a scheduled `OutboxPublisher`. **notification-service** consumes all three topics and writes per-user notification rows; any message it cannot process after retries is routed to `finflow.notification.dlq` (which currently has no consumer). All five Java services export traces to Zipkin and metrics to Prometheus/Grafana.

## Tech Stack

| Category | Technology | Version | Why It Is Used Here |
|---|---|---|---|
| Language | Java | 17 | `java.version`/`maven.compiler.*` = 17 across the reactor; runtime image is `eclipse-temurin:17-jre-alpine` |
| Framework | Spring Boot | 3.2.5 | Core framework for all five services (web, data-jpa, validation, actuator, security) |
| Framework | Spring Cloud Gateway | 2023.0.1 (`spring-cloud-starter-gateway`) | api-gateway routing, global filters (auth, rate limiting, header sanitization) |
| Framework | springdoc-openapi | 2.5.0 (`-starter-webmvc-ui` on services, `-starter-webflux-ui` on the gateway) | Generates `/v3/api-docs` per service; api-gateway aggregates them into one Swagger UI |
| Messaging | Apache Kafka | `confluentinc/cp-kafka:7.5.0` (KRaft mode, no Zookeeper) + `spring-kafka` | Async event bus for transfer/payment completion and failure events, consumed by notification-service |
| Database | PostgreSQL | `postgres:16-alpine` (one instance per service) | Durable storage for users, wallets/ledger, payments, notifications; schema managed by Flyway |
| Database | Spring Data JPA / Hibernate | (managed by spring-boot-dependencies 3.2.5) | ORM for all entities; `ddl-auto: validate` — schema is owned by Flyway, not Hibernate |
| Database | Flyway | `flyway-core` (managed) | Versioned schema migrations (`V1__*.sql`) run on startup for each service |
| Caching | — | — | No cache layer (e.g. Redis) is used; request-level idempotency dedup is implemented via a `idempotency_keys` table in Postgres with a 24h TTL (see Known Limitations for the rate limiter, which is also in-memory rather than Redis-backed) |
| Auth | JJWT | 0.12.5 (`jjwt-api`/`jjwt-impl`/`jjwt-jackson`) | HMAC-SHA384 JWT issuance (user-service) and validation (api-gateway), shared `jwt.secret` |
| Auth | Spring Security (crypto only) | `spring-boot-starter-security` (user-service) | Provides the `PasswordEncoder` (BCrypt) used for password hashing |
| Tracing | Micrometer Tracing Bridge Brave + Zipkin Reporter | (managed by spring-boot-dependencies) | Every service ships traces to Zipkin (`ZIPKIN_ENDPOINT`), sampling probability 1.0 |
| Metrics | Micrometer Registry Prometheus | (managed by spring-boot-dependencies) | `/actuator/prometheus` on every service, scraped by Prometheus and visualized in Grafana |
| Testing | JUnit 5, Mockito, AssertJ (`spring-boot-starter-test`) | (managed by spring-boot-dependencies) | Unit tests (e.g. `JwtServiceTest`, api-gateway filter tests) |
| Testing | Testcontainers | 1.20.4 (Postgres + Kafka modules, `junit-jupiter`) | `@SpringBootTest` integration tests spin up real Postgres + Kafka containers |
| Testing | k6 | external CLI (`load-test/k6-script.js`) | Load testing the gateway's auth and authenticated-read paths |
| Build | Maven multi-module reactor | root `pom.xml` (`com.finflow:finflow:1.0.0`, packaging `pom`) | Modules: `common`, `user-service`, `wallet-service`, `payment-service`, `notification-service`, `api-gateway`; `maven-compiler-plugin` 3.11.0, `spring-boot-maven-plugin` 3.2.5 |
| Containers | Docker (multi-stage) + Docker Compose | `maven:3.9.6-eclipse-temurin-17` build stage → `eclipse-temurin:17-jre-alpine` runtime, non-root `finflow` user | 13-container local stack defined in `docker-compose.yml` |
| CI | GitHub Actions | `.github/workflows/ci.yml` | `build-and-test` job runs `mvn -B verify`; `docker-build` job matrix-builds all 5 service images with `docker/build-push-action@v5` (`push: false`) |

## Quick Start

```bash
# 1. Clone the repository and enter it
git clone <repository-url>
cd FinFlow

# 2. Create your local environment file
cp .env.example .env
# Edit .env if you want non-default secrets (JWT_SECRET, INTERNAL_API_KEY)

# 3. Build and start the full stack
docker compose up --build
```

Required `.env` keys (see `.env.example`):

| Key | Default | Used by |
|---|---|---|
| `JWT_SECRET` | `finflow-super-secret-jwt-signing-key-minimum-32-characters-long` | user-service (issues), wallet-service & api-gateway (validate) — HMAC-SHA384, must be ≥ 32 chars |
| `INTERNAL_API_KEY` | `finflow-internal-service-to-service-secret-key` | user-service, wallet-service, payment-service — shared `X-Internal-Key` for `/internal/**` calls |

`docker compose up --build` starts **13 containers** total:

| Container | Image / Build | Host Port |
|---|---|---|
| `finflow-postgres-users` | `postgres:16-alpine` | 5434 → 5432 |
| `finflow-postgres-wallet` | `postgres:16-alpine` | 5433 → 5432 |
| `finflow-postgres-payment` | `postgres:16-alpine` | 5435 → 5432 |
| `finflow-postgres-notification` | `postgres:16-alpine` | 5436 → 5432 |
| `finflow-kafka` | `confluentinc/cp-kafka:7.5.0` (KRaft) | 9092 |
| `finflow-zipkin` | `openzipkin/zipkin:latest` | 9411 |
| `finflow-prometheus` | `prom/prometheus:latest` | 9090 |
| `finflow-grafana` | `grafana/grafana:latest` | 3000 |
| `finflow-user-service` | `user-service/Dockerfile` | 8081 |
| `finflow-wallet-service` | `wallet-service/Dockerfile` | 8082 |
| `finflow-payment-service` | `payment-service/Dockerfile` | 8083 |
| `finflow-notification-service` | `notification-service/Dockerfile` | 8084 |
| `finflow-api-gateway` | `api-gateway/Dockerfile` | 8080 |

Once all containers report healthy, the entire API is reachable through the gateway at `http://localhost:8080`.

## API Reference

All routes below (except `/internal/**`) are reached through the **api-gateway on port 8080**. The gateway's `JwtAuthenticationFilter` requires `Authorization: Bearer <token>` on every path except `/auth/register`, `/auth/login`, and the `/actuator`, `/v3/api-docs`, `/swagger-ui` prefixes; on success it injects `X-User-Id` and `X-User-Role` from the validated JWT claims (any client-supplied `X-User-Id`/`X-User-Role`/`X-Internal-Key` is stripped first by `HeaderSanitizationFilter`). All error responses share this shape (`com.finflow.common.dto.ErrorResponse`):

```json
{
  "status": 422,
  "error": "INSUFFICIENT_BALANCE",
  "message": "Wallet balance is insufficient",
  "timestamp": "2026-06-14T10:15:30Z"
}
```

### user-service (`AuthController`, `UserController`, `InternalUserController`)

#### `POST /auth/register`
Public (no token required).

Request body (`RegisterRequest`):
```json
{
  "name": "Alice Smith",
  "email": "alice@example.com",
  "phone": "9876543210",
  "password": "SecurePass1"
}
```
Validation: `name` not blank, max 100 chars; `email` not blank, valid email; `phone` not blank, matches `^[0-9]{10,13}$`; `password` not blank, min 8 chars.

Response `201 Created` (`RegisterResponse`):
```json
{
  "userId": "11111111-1111-1111-1111-111111111111",
  "email": "alice@example.com",
  "message": "Registration successful. Awaiting KYC verification."
}
```

Errors:
- `400 VALIDATION_ERROR` — bean validation failure, or email/phone already registered ("A user with this email already exists" / "A user with this phone number already exists")
- `500 INTERNAL_ERROR` — wallet-service call during registration failed ("Registration could not be completed. Please try again later.")

```bash
curl -X POST http://localhost:8080/auth/register \
  -H "Content-Type: application/json" \
  -d '{"name":"Alice Smith","email":"alice@example.com","phone":"9876543210","password":"SecurePass1"}'
```

#### `POST /auth/login`
Public (no token required).

Request body (`LoginRequest`):
```json
{ "email": "alice@example.com", "password": "SecurePass1" }
```

Response `200 OK` (`LoginResponse`):
```json
{
  "token": "eyJhbGciOiJIUzM4NCJ9...",
  "expiresAt": "2026-06-15T10:15:30Z",
  "userId": "11111111-1111-1111-1111-111111111111",
  "role": "USER"
}
```
Tokens are HS384-signed and valid for 24 hours (`JwtService.EXPIRY_HOURS`).

Errors:
- `401 UNAUTHORIZED` — "Invalid email or password"
- `403 USER_BLOCKED` — "This account has been blocked" (account `kycStatus == BLOCKED`)

```bash
curl -X POST http://localhost:8080/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"alice@example.com","password":"SecurePass1"}'
```

#### `GET /users/{id}`
Headers: `Authorization: Bearer <token>` (gateway injects `X-User-Id`/`X-User-Role`).

Caller must be the user themselves (`id == X-User-Id`) or have `X-User-Role: ADMIN`.

Response `200 OK` (`UserResponse`):
```json
{
  "id": "11111111-1111-1111-1111-111111111111",
  "name": "Alice Smith",
  "email": "alice@example.com",
  "phone": "9876543210",
  "kycStatus": "PENDING",
  "role": "USER",
  "createdAt": "2026-06-14T10:00:00Z",
  "updatedAt": "2026-06-14T10:00:00Z"
}
```

Errors:
- `401 UNAUTHORIZED` — "You are not allowed to view this user" (not self, not admin)
- `404 USER_NOT_FOUND`

```bash
curl http://localhost:8080/users/11111111-1111-1111-1111-111111111111 \
  -H "Authorization: Bearer $TOKEN"
```

#### `PATCH /users/{id}/kyc`
Headers: `Authorization: Bearer <token>` — caller's `X-User-Role` must be `ADMIN`.

Request body (`KycUpdateRequest`):
```json
{ "kycStatus": "VERIFIED" }
```
`kycStatus` must be `VERIFIED` or `BLOCKED`.

Response `200 OK`: `UserResponse` (same shape as above, with updated `kycStatus`).

Errors:
- `401 UNAUTHORIZED` — "Only admins can update KYC status"
- `400 VALIDATION_ERROR` — "kycStatus must be VERIFIED or BLOCKED"
- `404 USER_NOT_FOUND`

```bash
curl -X PATCH http://localhost:8080/users/11111111-1111-1111-1111-111111111111/kyc \
  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"kycStatus":"VERIFIED"}'
```

#### `GET /internal/users/{id}` (internal only)
Blocked at the gateway by `InternalPathBlockingFilter` (any path containing `/internal/` returns `404 NOT_FOUND`). Called directly, service-to-service, by wallet-service and payment-service on `user-service:8081`.

Headers: `X-Internal-Key: <internal.api-key>` (required).

Response `200 OK` (`InternalUserResponse`):
```json
{
  "id": "11111111-1111-1111-1111-111111111111",
  "name": "Alice Smith",
  "email": "alice@example.com",
  "kycStatus": "VERIFIED",
  "role": "USER"
}
```

Errors:
- `401 UNAUTHORIZED` — "Invalid or missing internal API key"
- `404 USER_NOT_FOUND`

```bash
curl http://localhost:8081/internal/users/11111111-1111-1111-1111-111111111111 \
  -H "X-Internal-Key: finflow-internal-service-to-service-secret-key"
```

### wallet-service (`WalletController`, `InternalWalletController`)

#### `POST /wallets/transfer`
Headers: `Authorization: Bearer <token>` (gateway injects `X-User-Id`); `Idempotency-Key: <unique-string>` (**required** — missing/blank returns `400 VALIDATION_ERROR` "Idempotency-Key header is required").

Request body (`TransferRequest`):
```json
{
  "receiverUserId": "22222222-2222-2222-2222-222222222222",
  "amount": 100.00,
  "description": "Lunch money"
}
```
Validation: `receiverUserId` required; `amount` required, `>= 0.01`; `description` max 255 chars, optional.

Response `200 OK` (`TransferResponse`):
```json
{
  "transactionId": "33333333-3333-3333-3333-333333333333",
  "senderBalance": 900.00,
  "status": "SUCCESS"
}
```

Errors:
- `400 VALIDATION_ERROR` — missing `Idempotency-Key`, bean validation failure, or self-transfer ("Cannot transfer money to yourself")
- `404 WALLET_NOT_FOUND` — "Sender wallet not found" / "Receiver wallet not found"
- `403 KYC_NOT_VERIFIED` — "Sender KYC is not verified"
- `422 INSUFFICIENT_BALANCE` — "Wallet balance is insufficient"
- `409 DUPLICATE_REQUEST` — concurrent-update conflict (`OptimisticLockingFailureException`/`JpaSystemException`) — "The request could not be completed due to a concurrent update. Please retry."

```bash
curl -X POST http://localhost:8080/wallets/transfer \
  -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d '{"receiverUserId":"22222222-2222-2222-2222-222222222222","amount":100.00,"description":"Lunch money"}'
```

#### `GET /wallets/me/balance`
Headers: `Authorization: Bearer <token>`.

Response `200 OK` (`BalanceResponse`):
```json
{
  "walletId": "44444444-4444-4444-4444-444444444444",
  "balance": 900.00,
  "currency": "INR"
}
```

Errors:
- `404 WALLET_NOT_FOUND` — "Wallet not found for user: <userId>"

```bash
curl http://localhost:8080/wallets/me/balance -H "Authorization: Bearer $TOKEN"
```

#### `GET /wallets/me/transactions`
Headers: `Authorization: Bearer <token>`.

Query params: `page` (default `0`), `size` (default `20`, clamped to 1–100), `from`, `to` (optional, ISO-8601 date-time, e.g. `2026-06-01T00:00:00Z`).

Response `200 OK`: Spring Data `Page<TransactionResponse>` — `content` array of:
```json
{
  "id": "55555555-5555-5555-5555-555555555555",
  "transactionId": "33333333-3333-3333-3333-333333333333",
  "entryType": "DEBIT",
  "amount": 100.00,
  "description": "Lunch money",
  "createdAt": "2026-06-14T10:20:00Z"
}
```
plus standard `Page` fields (`totalElements`, `totalPages`, `number`, `size`, ...).

Errors:
- `404 WALLET_NOT_FOUND`

```bash
curl "http://localhost:8080/wallets/me/transactions?page=0&size=20" \
  -H "Authorization: Bearer $TOKEN"
```

#### `POST /internal/wallets` (internal only)
Blocked at the gateway. Called by user-service on `wallet-service:8082` during registration.

Headers: `X-Internal-Key: <internal.api-key>` (required).

Request body (`CreateWalletRequest`):
```json
{ "userId": "11111111-1111-1111-1111-111111111111" }
```

Response `201 Created` (`CreateWalletResponse`):
```json
{
  "walletId": "44444444-4444-4444-4444-444444444444",
  "userId": "11111111-1111-1111-1111-111111111111",
  "currency": "INR"
}
```
If a wallet already exists for `userId`, the existing wallet is returned (still `201`).

Errors:
- `401 UNAUTHORIZED` — "Invalid or missing internal API key"

```bash
curl -X POST http://localhost:8082/internal/wallets \
  -H "X-Internal-Key: finflow-internal-service-to-service-secret-key" \
  -H "Content-Type: application/json" \
  -d '{"userId":"11111111-1111-1111-1111-111111111111"}'
```

#### `POST /internal/wallets/credit` / `POST /internal/wallets/debit` (internal only)
Blocked at the gateway. Called by payment-service on `wallet-service:8082` for top-ups, withdrawals, and compensating reversals.

Headers: `X-Internal-Key: <internal.api-key>` (required).

Request body (`CreditDebitRequest`):
```json
{
  "userId": "11111111-1111-1111-1111-111111111111",
  "amount": 500.00,
  "referenceId": "a-unique-idempotency-key"
}
```
Validation: `userId` required; `amount` required, `>= 0.01`; `referenceId` not blank (also used as the idempotency key for this operation).

Response `200 OK` (`CreditDebitResponse`):
```json
{
  "walletId": "44444444-4444-4444-4444-444444444444",
  "newBalance": 1400.00
}
```

Errors:
- `401 UNAUTHORIZED` — "Invalid or missing internal API key"
- `404 WALLET_NOT_FOUND`
- `422 INSUFFICIENT_BALANCE` — debit only, "Wallet balance is insufficient"
- `409 DUPLICATE_REQUEST` — concurrent-update conflict

```bash
curl -X POST http://localhost:8082/internal/wallets/credit \
  -H "X-Internal-Key: finflow-internal-service-to-service-secret-key" \
  -H "Content-Type: application/json" \
  -d '{"userId":"11111111-1111-1111-1111-111111111111","amount":500.00,"referenceId":"topup-12345"}'
```

### payment-service (`PaymentController`)

#### `POST /payments/topup`
Headers: `Authorization: Bearer <token>` (gateway injects `X-User-Id`); `Idempotency-Key: <unique-string>` (**required**).

Request body (`TopUpRequest`):
```json
{ "amount": 500.00 }
```
Validation: `amount` required, `>= 0.01`.

Response `200 OK` (`PaymentResponse`):
```json
{
  "transactionId": "66666666-6666-6666-6666-666666666666",
  "type": "TOPUP",
  "status": "COMPLETED",
  "amount": 500.00,
  "walletBalance": 1400.00
}
```

Errors:
- `400 VALIDATION_ERROR` — missing `Idempotency-Key` or bean validation failure
- `403 KYC_NOT_VERIFIED` — "KYC verification is required to add money"
- `502 PAYMENT_FAILED` — the mock bank declined the request (see Known Limitations for the trigger amount), e.g. "Bank declined the top-up request"
- `409 DUPLICATE_REQUEST` — concurrent-update conflict

```bash
curl -X POST http://localhost:8080/payments/topup \
  -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d '{"amount":500.00}'
```

#### `POST /payments/withdraw`
Headers: `Authorization: Bearer <token>` (gateway injects `X-User-Id`); `Idempotency-Key: <unique-string>` (**required**).

Request body (`WithdrawalRequest`):
```json
{ "amount": 200.00 }
```
Validation: `amount` required, `>= 0.01`.

Response `200 OK` (`PaymentResponse`):
```json
{
  "transactionId": "77777777-7777-7777-7777-777777777777",
  "type": "WITHDRAWAL",
  "status": "COMPLETED",
  "amount": 200.00,
  "walletBalance": 1200.00
}
```

Errors:
- `400 VALIDATION_ERROR` — missing `Idempotency-Key` or bean validation failure
- `403 KYC_NOT_VERIFIED` — "KYC verification is required to withdraw money"
- `422 INSUFFICIENT_BALANCE` — propagated from wallet-service's debit if the wallet has insufficient funds
- `502 PAYMENT_FAILED` — the mock bank declined the withdrawal (e.g. "Bank rejected the withdrawal request"); the wallet debit is automatically reversed (see Critical Data Flows)
- `409 DUPLICATE_REQUEST` — concurrent-update conflict

```bash
curl -X POST http://localhost:8080/payments/withdraw \
  -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" \
  -H "Content-Type: application/json" \
  -d '{"amount":200.00}'
```

#### `GET /payments/me/transactions`
Headers: `Authorization: Bearer <token>`.

Query params: `page` (default `0`), `size` (default `20`, clamped to 1–100).

Response `200 OK`: Spring Data `Page<TransactionResponse>` — `content` array of:
```json
{
  "id": "66666666-6666-6666-6666-666666666666",
  "type": "TOPUP",
  "amount": 500.00,
  "status": "COMPLETED",
  "bankReferenceId": "BANK-TOPUP-...",
  "failureReason": null,
  "createdAt": "2026-06-14T10:25:00Z"
}
```

```bash
curl "http://localhost:8080/payments/me/transactions?page=0&size=20" \
  -H "Authorization: Bearer $TOKEN"
```

### notification-service (`NotificationController`)

#### `GET /notifications/me`
Headers: `Authorization: Bearer <token>` (gateway injects `X-User-Id`).

Query params: `page` (default `0`), `size` (default `20`, clamped to 1–100).

Response `200 OK`: Spring Data `Page<NotificationResponse>` — `content` array of:
```json
{
  "id": "88888888-8888-8888-8888-888888888888",
  "type": "TRANSFER_COMPLETED",
  "message": "You sent ₹100.00 to Bob. Transaction ID: 33333333-3333-3333-3333-333333333333",
  "createdAt": "2026-06-14T10:20:05Z"
}
```

Errors:
- `400 VALIDATION_ERROR` — missing `X-User-Id` header (`MissingRequestHeaderException`)
- `500 INTERNAL_ERROR` — unexpected error

```bash
curl "http://localhost:8080/notifications/me?page=0&size=20" \
  -H "Authorization: Bearer $TOKEN"
```

## Critical Data Flows

### 1. P2P Transfer — `TransferService.transfer`

1. Client calls `POST /wallets/transfer` with `X-User-Id` (from JWT) and an `Idempotency-Key`.
2. **Idempotency check**: `idempotencyStore.evictIfExpired` + `findCached` — if this key was already processed, the cached `TransferResponse` is returned immediately (no re-execution).
3. Self-transfer guard: sender == receiver throws `ValidationException`.
4. Both sender and receiver wallets are looked up by `walletRepository.findByUserId`; missing wallet throws `WalletNotFoundException`.
5. Sender's KYC status is fetched via `userServiceClient.getUser(senderId)` (`GET /internal/users/{id}` on user-service); must be `VERIFIED` or `KycNotVerifiedException` is thrown. Receiver's user record is also fetched (for the notification names).
6. Both wallets are locked with `walletRepository.lockWalletByUserId` (`SELECT ... FOR UPDATE`, `PESSIMISTIC_WRITE`) in **lexicographic order of `senderId`/`receiverId` UUIDs** to prevent deadlocks on concurrent reverse transfers.
7. Sender balance is recomputed via `ledgerEntryRepository.computeBalance` (`SUM(CREDIT) - SUM(DEBIT)`); if less than the transfer amount, `InsufficientBalanceException` is thrown.
8. A shared `transactionId` (UUID) is generated, and two `ledger_entries` rows are written: a `DEBIT` for the sender's wallet and a `CREDIT` for the receiver's wallet.
9. The sender's new balance is recomputed and returned in the `TransferResponse`.
10. A `TransferCompletedEvent` is written to the `outbox_events` table (topic `finflow.transfer.completed`) via `OutboxEventWriter.write` — same DB transaction as the ledger writes.
11. The response is cached via `idempotencyStore.save` (24h TTL) before returning.

The whole method runs `@Transactional(isolation = Isolation.SERIALIZABLE)` and is `@Retryable` on `ConcurrencyFailureException` (up to 10 attempts, exponential backoff 25ms→500ms).

**Async tail**: `OutboxPublisher.publish()` (every 5s) sends the `TransferCompletedEvent` to Kafka topic `finflow.transfer.completed`. `TransferCompletedConsumer` in notification-service consumes it and calls `NotificationService.process` twice — once for the sender (`"You sent ... to <receiver>"`, eventId `<eventId>:sender`) and once for the receiver (`"You received ... from <sender>"`, eventId `<eventId>:receiver`).

### 2. Top-Up — `PaymentService.topUp`

1. Client calls `POST /payments/topup` with `X-User-Id` and `Idempotency-Key`.
2. Idempotency check via `idempotencyStore.findCached` — cached responses are returned without re-calling the bank or wallet.
3. KYC check via `userServiceClient.getUser(userId)`; must be `VERIFIED` or `KycNotVerifiedException`.
4. `MockBankApiClient.processTopUp(userId, amount, idempotencyKey)` simulates the bank call.
5. On success, `walletServiceClient.credit(userId, amount, idempotencyKey)` calls wallet-service's `POST /internal/wallets/credit`, which (inside its own `SERIALIZABLE` transaction) locks the wallet, writes a `CREDIT` ledger entry, recomputes the balance, and writes a `PaymentCompletedEvent` (type `TOPUP`) to its own outbox (topic `finflow.payment.completed`).
6. A `PaymentTransaction` row with `status=COMPLETED` and the mock `bankReferenceId` is saved, the response is cached, and `PaymentResponse` is returned with the new `walletBalance`.

**Async tail**: `OutboxPublisher` (wallet-service) publishes `finflow.payment.completed`; `PaymentCompletedConsumer` in notification-service writes a notification: `"<amount> has been credited to your wallet. Reference: <paymentId>"`.

### 3. Withdrawal with Compensating Transaction — `PaymentService.withdraw`

1. Client calls `POST /payments/withdraw` with `X-User-Id` and `Idempotency-Key`.
2. Idempotency check, then KYC check (same as top-up).
3. `walletServiceClient.debit(userId, amount, idempotencyKey)` is called **first** — wallet-service locks the wallet, checks the balance (`InsufficientBalanceException` if too low), writes a `DEBIT` ledger entry, and emits a `PaymentCompletedEvent` (type `WITHDRAWAL`) to its outbox.
4. `MockBankApiClient.processWithdrawal(userId, amount, idempotencyKey)` simulates the bank call.
5. **If the bank declines** (`bankResponse.success() == false`):
   - **Compensating transaction**: `walletServiceClient.credit(userId, amount, idempotencyKey + "-reversal")` is called immediately — a *different* idempotency key (`COMPENSATION_SUFFIX = "-reversal"`) so it is not deduplicated against the original debit, refunding the wallet.
   - `recordFailedTransaction` saves a `PaymentTransaction` with `status=FAILED` and the bank's `failureReason`.
   - `emitPaymentFailedEvent` writes a `PaymentFailedEvent` to the outbox (topic `finflow.payment.failed`).
   - A `PaymentFailedBusinessException` is thrown, mapped to `502 PAYMENT_FAILED`. The method is annotated `@Transactional(noRollbackFor = PaymentFailedBusinessException.class)`, so the `FAILED` transaction row and the outbox write **commit** despite the exception.
6. If the bank approves, a `PaymentTransaction` with `status=COMPLETED` is saved and `PaymentResponse` is returned with the post-debit `walletBalance`.

**Async tail (failure case)**: `OutboxPublisher` (payment-service) publishes `finflow.payment.failed`; `PaymentFailedConsumer` in notification-service writes a notification: `"Your withdrawal of <amount> failed: <reason>"`. The compensating credit (step 5) emits its own `finflow.payment.completed` event from wallet-service tagged type `REVERSAL`, which `PaymentCompletedConsumer` turns into a `PAYMENT_REVERSAL` notification: `"Your failed withdrawal of <amount> has been refunded to your wallet. Reference: <paymentId>"` — refunded to your wallet, not credited to your wallet.

## Design Decisions

### Double-entry ledger vs. balance column
`wallets` has **no balance column**. Every credit/debit is an immutable row in `ledger_entries` (`entry_type` `CREDIT`/`DEBIT`, `amount > 0` via a `CHECK` constraint), and the current balance is always derived as `SUM(CREDIT) - SUM(DEBIT)` via `LedgerEntryRepository.computeBalance`. This makes every balance change auditable, makes "replaying" history trivial, and removes an entire class of bugs where a cached/denormalized balance drifts from the transaction log.

### Transactional outbox vs. direct Kafka publish
Wallet-service and payment-service never call `kafkaTemplate.send()` directly from a request thread. Instead, `OutboxEventWriter.write(topic, payload)` inserts a row into that service's own `outbox_events` table **inside the same database transaction** as the ledger/payment write. A separate `OutboxPublisher.publish()` (`@Scheduled(fixedDelay = 5000)`) polls `findTop100ByPublishedFalseOrderByCreatedAtAsc`, sends each to Kafka with `kafkaTemplate.send(...).get(5, TimeUnit.SECONDS)`, and marks it `published=true` only on success. This guarantees the event is recorded if and only if the business transaction committed, eliminating the classic "DB commit succeeded but the Kafka publish was lost" failure mode — at the cost of up to ~5s publish latency.

### Pessimistic vs. optimistic locking
Balance-affecting operations (`TransferService.transfer`, `WalletService.credit`/`debit`) acquire a `PESSIMISTIC_WRITE` row lock on the wallet via `WalletRepository.lockWalletByUserId` (`SELECT ... FOR UPDATE`), combined with `@Transactional(isolation = Isolation.SERIALIZABLE)`. For money movement, an optimistic-locking (version-column) approach would mean concurrent transfers on the same wallet routinely abort and retry at the application layer with no guaranteed forward progress under contention. The pessimistic lock instead serializes access to a given wallet at the database level; the `@Retryable(retryFor = ConcurrencyFailureException.class, maxAttempts = 10, backoff = ...)` annotation only exists to absorb the rare Postgres serialization-failure error under `SERIALIZABLE`, not as the primary concurrency strategy.

### Consistent lock ordering
`TransferService.transfer` computes `first`/`second` as `senderId.toString().compareTo(receiverId.toString()) < 0 ? senderId : receiverId` (and vice versa) and locks wallets in that order, **regardless of who is sender vs. receiver**. Without this, two concurrent transfers in opposite directions (A→B and B→A) could each lock one wallet and then block forever waiting for the other — a classic deadlock. Locking in a single global order across all transfers makes that impossible.

### Kafka vs. HTTP for notifications
Transfer/payment completion and failure notify users via Kafka topics (`finflow.transfer.completed`, `finflow.payment.completed`, `finflow.payment.failed`) rather than a synchronous HTTP call from wallet-service/payment-service to notification-service. This means a slow or temporarily-down notification-service can never block or fail a money-movement request — the outbox guarantees the event is durably queued and notification-service catches up whenever it's available. `KafkaConsumerConfig`'s `DefaultErrorHandler` (with a `DeadLetterPublishingRecoverer`, `FixedBackOff(1000ms, 2 retries)`) further isolates notification-processing failures from the rest of the system by routing poison messages to `finflow.notification.dlq`.

### Database-per-service
Each of the four services with persistent state (user, wallet, payment, notification) owns its own PostgreSQL instance (`postgres-users`, `postgres-wallet`, `postgres-payment`, `postgres-notification`) and its own Flyway migration. No service ever queries another service's tables directly. Cross-service data needs are met either synchronously over HTTP (`/internal/**` — e.g. KYC lookups, wallet creation, credit/debit) or asynchronously over Kafka (notification events). This lets each service evolve its schema independently and matches the "one deployable, one database" boundary used throughout the system.

## Correctness Guarantees

| Guarantee | Mechanism | Where In Code |
|---|---|---|
| No overdraft | Balance recomputed from `ledger_entries` **after** acquiring a `PESSIMISTIC_WRITE` lock on the wallet, inside a `SERIALIZABLE` transaction; `InsufficientBalanceException` (→ `422 INSUFFICIENT_BALANCE`) if insufficient. DB-level `CHECK (amount > 0)` on `ledger_entries`. | `TransferService.transfer` (steps 6–7), `WalletService.debit`; `V1__create_wallet_schema.sql` |
| No duplicate transfer execution | `Idempotency-Key` header is required on `POST /wallets/transfer`; the response for a given key is cached in `idempotency_keys` (24h TTL) and replayed verbatim on retry, without re-running the transfer logic. | `TransferService.transfer` (idempotency check at start, `idempotencyStore.save` at end); `IdempotencyStore`; `V1__create_wallet_schema.sql` (`idempotency_keys` table) |
| No lost Kafka events | Transactional outbox: the event row is written in the **same DB transaction** as the ledger/payment write (`outbox_events`), then a separate scheduled job publishes it to Kafka and marks it `published=true` only after a successful send. | `OutboxEventWriter.write`, `OutboxPublisher.publish` (`@Scheduled(fixedDelay = 5000)`) in wallet-service and payment-service |
| No duplicate notification delivery | `notifications.event_id` has a `UNIQUE` constraint; `NotificationService.process` checks `existsByEventId` and skips processing (no second send, no second row) if the event was already handled. | `NotificationService.process`; `V1__create_notification_schema.sql` |
| Failed withdrawal auto-reversal | If the mock bank declines a withdrawal, `PaymentService.withdraw` immediately calls `walletServiceClient.credit(userId, amount, idempotencyKey + "-reversal")` to refund the wallet that was already debited, then records the `FAILED` transaction (`@Transactional(noRollbackFor = PaymentFailedBusinessException.class)` ensures this commits despite the thrown exception). | `PaymentService.withdraw` (compensation block, `COMPENSATION_SUFFIX = "-reversal"`) |

## Observability

| Tool | URL | Credentials |
|---|---|---|
| Swagger UI (aggregated) | http://localhost:8080/swagger-ui.html | None — public path (`/swagger-ui` is exempt from JWT auth) |
| Zipkin | http://localhost:9411 | None |
| Prometheus | http://localhost:9090 | None |
| Grafana | http://localhost:3000 | `admin` / `admin` (`GF_SECURITY_ADMIN_USER` / `GF_SECURITY_ADMIN_PASSWORD`); anonymous `Viewer` access is also enabled (`GF_AUTH_ANONYMOUS_ENABLED=true`) |

The aggregated Swagger UI pulls `/v3/api-docs/{user-service,wallet-service,payment-service,notification-service}` through gateway routes that `RewritePath` each to `/v3/api-docs` on the corresponding service. Grafana is pre-provisioned (`./observability/grafana/provisioning`) with a Prometheus datasource and a `finflow-overview` dashboard (`./observability/grafana/dashboards/finflow-overview.json`); Prometheus scrape config lives in `./observability/prometheus/prometheus.yml`.

## Running Tests

```bash
# Unit tests only (fast, no Docker required)
mvn test

# Unit + integration tests (Testcontainers spins up Postgres + Kafka — requires Docker)
mvn verify
```

| Test Class | What It Tests | What It Asserts |
|---|---|---|
| `user-service` — `JwtServiceTest` (`security/JwtServiceTest.java`) | JWT issuance/validation via `JwtService` | `issueToken_thenValidate_returnsExpectedClaims`: subject/email/role/kycStatus claims round-trip and expiration is in the future. `validateToken_withExpiredToken_throwsExpiredJwtException`: an expired token throws `ExpiredJwtException`. `validateToken_withTamperedToken_throwsSignatureException`: a token with a flipped signature byte throws `SignatureException`. |
| `wallet-service` — `WalletServiceIntegrationTest` (`@SpringBootTest @Testcontainers`, Postgres + Kafka containers) | `TransferService.transfer` and `WalletService` against a real database | `concurrentTransfers_exactlyHalfSucceed`: 20 threads each transfer 100 from a 1000 balance concurrently — exactly 10 succeed and 10 throw `InsufficientBalanceException`; sender ends at 0, receiver ends at 1000. `idempotentTransfer_replayReturnsCachedResponseWithoutDuplicateLedgerEntries`: same `Idempotency-Key` called twice returns the same `transactionId` and only 2 ledger entries exist for it. `selfTransfer_throwsValidationException`. `insufficientBalance_throwsInsufficientBalanceException`. |
| `payment-service` — `PaymentServiceIntegrationTest` (`@SpringBootTest @Testcontainers`, Postgres + Kafka containers, user/wallet clients mocked) | `PaymentService.topUp`/`withdraw` | `topUp_success_recordsCompletedTransactionAndCreditsWallet`: response is `TOPUP`/`COMPLETED`, wallet credited once, one `COMPLETED` `PaymentTransaction` saved. `topUp_bankDecline_throwsAndRecordsFailedTransactionWithoutCreditingWallet`: amount `99999.99` throws `PaymentFailedBusinessException`, wallet never credited, one `FAILED` transaction saved. `withdraw_success_recordsCompletedTransactionAndDebitsWallet`: response is `WITHDRAWAL`/`COMPLETED`, wallet debited once, never credited. `withdraw_bankDecline_compensatesByCreditingWalletBack`: amount `99999.99` debits once then credits back once with key `<idempotencyKey>-reversal`, and a `FAILED` transaction is saved. `topUp_idempotentRetry_returnsCachedResponseWithoutSecondWalletCredit`: same key called twice returns the same `transactionId` and credits the wallet only once. `topUp_kycNotVerified_throwsAndDoesNotCallBankOrWallet`: non-`VERIFIED` KYC throws `KycNotVerifiedException` and never calls wallet-service. |
| `notification-service` — `NotificationServiceIntegrationTest` (`@SpringBootTest @Testcontainers`, Postgres + Kafka containers) | Kafka consumers + `NotificationService` | `transferCompletedEvent_createsNotificationsForSenderAndReceiver`: a `TransferCompletedEvent` produces a `:sender` notification containing "sent"/receiver name and a `:receiver` notification containing "received"/sender name. `paymentCompletedEvent_createsNotificationForUser`: a `PaymentCompletedEvent` of type `TOPUP` creates a `PAYMENT_COMPLETED` notification containing "credited to". `paymentReversalEvent_createsNotificationWithRefundMessage`: a `PaymentCompletedEvent` of type `REVERSAL` creates a `PAYMENT_REVERSAL` notification containing "refunded" and not containing "credited to your wallet". `paymentFailedEvent_createsNotificationWithReason`: creates a `PAYMENT_FAILED` notification containing "withdrawal" and the bank's failure reason. `duplicateEvent_isNotProcessedTwice`: sending the same event twice results in exactly one notification row. `malformedPayload_isRoutedToDeadLetterQueue`: an invalid-JSON message on `finflow.payment.failed` ends up on `finflow.notification.dlq` with its original payload. |
| `api-gateway` — `JwtAuthenticationFilterTest` | `JwtAuthenticationFilter` | `publicAuthPath_passesThroughWithoutToken`: `/auth/login` passes through without a token. `protectedPath_withoutAuthorizationHeader_returns401`: protected path without `Authorization` returns `401`. `protectedPath_withValidToken_setsUserHeadersAndForwards`: valid token sets `X-User-Id`/`X-User-Role` and forwards. `protectedPath_withExpiredToken_returns401`: expired token returns `401`. |
| `api-gateway` — `InternalPathBlockingFilterTest` | `InternalPathBlockingFilter` | `internalPath_isBlockedWith404`: any `/internal/...` path returns `404`. `publicPath_isForwarded`: a non-internal path is forwarded. |
| `api-gateway` — `RateLimitingFilterTest` | `RateLimitingFilter` | `requestsWithinCapacity_areForwarded_thenExcessIsRejected`: with capacity 2, the first 2 requests forward and the 3rd returns `429 TOO_MANY_REQUESTS`. `differentUsers_haveIndependentLimits`: with capacity 1, two different `X-User-Id` values each get their own request forwarded. |
| `api-gateway` — `HeaderSanitizationFilterTest` | `HeaderSanitizationFilter` | `spoofableHeaders_areStrippedBeforeForwarding`: client-supplied `X-User-Id`, `X-User-Role`, `X-Internal-Key` are all `null` after the filter. |
| `api-gateway` — `ApiGatewayApplicationTest` (`@SpringBootTest`, random port) | End-to-end gateway wiring | `actuatorHealth_isReachableWithoutAuthentication`: `/actuator/health` returns `200` without auth. `internalPath_isBlocked`: `/internal/users/{id}` returns `404`. `protectedRoute_withoutToken_isUnauthorized`: `/wallets/me/balance` without a token returns `401`. |

## Load Testing

```bash
k6 run load-test/k6-script.js
# Optional overrides:
# k6 run -e BASE_URL=http://localhost:8080 -e USER_POOL_SIZE=20 load-test/k6-script.js
```

The script runs two scenarios against the gateway (`BASE_URL`, default `http://localhost:8080`):

- **`authentication`** (`constant-arrival-rate`, 2 iterations/sec for 2 minutes, 10–30 VUs): repeatedly calls `authFlow` → `POST /auth/register` then `POST /auth/login` with freshly generated users.
- **`authenticated_reads`** (`ramping-vus`, 0→20 over 30s, hold 20 for 1m30s, 20→0 over 30s): `setup()` first registers/logs in a pool of `USER_POOL_SIZE` (default 20) users; each VU then runs `authenticatedReadFlow`, which calls in sequence `GET /users/{userId}`, `GET /wallets/me/balance`, `GET /wallets/me/transactions`, `GET /payments/me/transactions`, `GET /notifications/me`.

Both scenarios treat `429` as an expected outcome (`http.expectedStatuses(200, 201, 429)`), tracked separately via a custom `rate_limited_responses` Rate metric, since the gateway's `RateLimitingFilter` (`gateway.rate-limit.capacity`/`window-seconds`, default 100 requests/60s per `X-User-Id` or client IP) is expected to shed load under sustained traffic.

Thresholds: `http_req_failed` rate `< 0.01`; overall `http_req_duration` p95 `< 500ms`; `login` p95 `< 800ms` (BCrypt cost-12 verification dominates); `balance` p95 `< 400ms`.

Example results from a local run:

| Metric | Result |
|---|---|
| Total requests | 6,515 |
| Checks passed | 100% |
| `http_req_failed` | 0% |
| `http_req_duration` p95 (overall) | 15.56ms |
| `http_req_duration{endpoint:login}` p95 | 672.97ms |
| `http_req_duration{endpoint:balance}` p95 | 8.01ms |

## Known Limitations

- **In-memory, per-instance rate limiting.** `RateLimitingFilter` in api-gateway stores request counts in a local `ConcurrentHashMap<String, RequestWindow>` (fixed-window, default 100 requests/60s per `X-User-Id` or client IP) — it is **not** backed by Redis or any shared store. If `api-gateway` is scaled to multiple instances, each instance enforces its own independent limit, so the effective global limit becomes `capacity × instance_count` rather than a single shared budget, and a client could be routed to whichever instance has the most remaining quota.
- **Mock bank integration only.** `MockBankApiClient` does not call any real bank/payment processor. It deterministically declines any top-up or withdrawal for exactly `amount == 99999.99` (`FAILURE_TRIGGER_AMOUNT`) and approves everything else with a synthetic `bankReferenceId` — there is no real settlement, latency, or failure-mode diversity.
- **Notification DLQ has no consumer.** `KafkaConsumerConfig`'s `DeadLetterPublishingRecoverer` routes messages that fail processing (after a `FixedBackOff(1000ms, 2 retries)`) to `finflow.notification.dlq`, but nothing in the codebase subscribes to that topic — messages there require manual inspection/replay.
- **Static shared secrets, no rotation/revocation.** `JWT_SECRET` and `INTERNAL_API_KEY` are single static values shared across all services via environment variables (with hardcoded defaults in every `application.yml`); JWTs are valid for 24 hours with no refresh or revocation/blacklist mechanism.
- **No UI.** FinFlow is a backend-only platform — all interaction is via the REST API described above (or Swagger UI for exploration).

## Project Structure

```
FinFlow/
├── .env.example
├── docker-compose.yml
├── pom.xml                                 # root reactor (com.finflow:finflow:1.0.0, packaging=pom)
├── .github/
│   └── workflows/
│       └── ci.yml
├── common/                                 # shared library (no Spring Boot app)
│   ├── pom.xml
│   └── src/main/java/com/finflow/common/
│       ├── constants/
│       │   ├── ErrorCode.java
│       │   └── KafkaTopics.java
│       ├── dto/
│       │   └── ErrorResponse.java
│       ├── events/
│       │   ├── PaymentCompletedEvent.java
│       │   ├── PaymentFailedEvent.java
│       │   └── TransferCompletedEvent.java
│       └── exception/
│           ├── DuplicateRequestException.java
│           ├── FinFlowException.java
│           ├── InsufficientBalanceException.java
│           ├── InternalErrorException.java
│           ├── KycNotVerifiedException.java
│           ├── PaymentFailedBusinessException.java
│           ├── UnauthorizedException.java
│           ├── UserBlockedException.java
│           ├── UserNotFoundException.java
│           ├── ValidationException.java
│           └── WalletNotFoundException.java
├── user-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/finflow/userservice/
│       │   │   ├── UserServiceApplication.java
│       │   │   ├── client/
│       │   │   │   ├── WalletServiceClient.java
│       │   │   │   └── dto/
│       │   │   │       ├── CreateWalletRequest.java
│       │   │   │       └── CreateWalletResponse.java
│       │   │   ├── config/
│       │   │   │   ├── OpenApiConfig.java
│       │   │   │   └── RestTemplateConfig.java
│       │   │   ├── constants/
│       │   │   │   ├── KycStatus.java
│       │   │   │   └── UserRole.java
│       │   │   ├── controller/
│       │   │   │   ├── AuthController.java
│       │   │   │   ├── InternalUserController.java
│       │   │   │   └── UserController.java
│       │   │   ├── dto/
│       │   │   │   ├── InternalUserResponse.java
│       │   │   │   ├── KycUpdateRequest.java
│       │   │   │   ├── LoginRequest.java
│       │   │   │   ├── LoginResponse.java
│       │   │   │   ├── RegisterRequest.java
│       │   │   │   ├── RegisterResponse.java
│       │   │   │   └── UserResponse.java
│       │   │   ├── entity/
│       │   │   │   └── User.java
│       │   │   ├── exception/
│       │   │   │   ├── GlobalExceptionHandler.java
│       │   │   │   └── WalletServiceException.java
│       │   │   ├── filter/
│       │   │   │   └── CorrelationIdFilter.java
│       │   │   ├── repository/
│       │   │   │   └── UserRepository.java
│       │   │   ├── security/
│       │   │   │   ├── JwtService.java
│       │   │   │   └── SecurityConfig.java
│       │   │   └── service/
│       │   │       ├── AuthService.java
│       │   │       └── UserService.java
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── logback-spring.xml
│       │       └── db/migration/
│       │           └── V1__create_users.sql
│       └── test/java/com/finflow/userservice/
│           └── security/JwtServiceTest.java
├── wallet-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/finflow/walletservice/
│       │   │   ├── WalletServiceApplication.java
│       │   │   ├── client/
│       │   │   │   ├── UserServiceClient.java
│       │   │   │   ├── UserServiceUnavailableException.java
│       │   │   │   └── dto/InternalUserResponse.java
│       │   │   ├── config/
│       │   │   │   ├── OpenApiConfig.java
│       │   │   │   └── RestTemplateConfig.java
│       │   │   ├── controller/
│       │   │   │   ├── InternalWalletController.java
│       │   │   │   └── WalletController.java
│       │   │   ├── dto/
│       │   │   │   ├── BalanceResponse.java
│       │   │   │   ├── CreateWalletRequest.java
│       │   │   │   ├── CreateWalletResponse.java
│       │   │   │   ├── CreditDebitRequest.java
│       │   │   │   ├── CreditDebitResponse.java
│       │   │   │   ├── TransactionResponse.java
│       │   │   │   ├── TransferRequest.java
│       │   │   │   └── TransferResponse.java
│       │   │   ├── entity/
│       │   │   │   ├── EntryType.java
│       │   │   │   ├── IdempotencyKey.java
│       │   │   │   ├── LedgerEntry.java
│       │   │   │   ├── OutboxEvent.java
│       │   │   │   └── Wallet.java
│       │   │   ├── exception/GlobalExceptionHandler.java
│       │   │   ├── filter/CorrelationIdFilter.java
│       │   │   ├── outbox/OutboxPublisher.java
│       │   │   ├── repository/
│       │   │   │   ├── IdempotencyKeyRepository.java
│       │   │   │   ├── LedgerEntryRepository.java
│       │   │   │   ├── OutboxEventRepository.java
│       │   │   │   └── WalletRepository.java
│       │   │   └── service/
│       │   │       ├── IdempotencyStore.java
│       │   │       ├── OutboxEventWriter.java
│       │   │       ├── TransferService.java
│       │   │       └── WalletService.java
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── logback-spring.xml
│       │       └── db/migration/
│       │           └── V1__create_wallet_schema.sql
│       └── test/java/com/finflow/walletservice/
│           └── WalletServiceIntegrationTest.java
├── payment-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/finflow/paymentservice/
│       │   │   ├── PaymentServiceApplication.java
│       │   │   ├── client/
│       │   │   │   ├── UserServiceClient.java
│       │   │   │   ├── UserServiceUnavailableException.java
│       │   │   │   ├── WalletServiceClient.java
│       │   │   │   ├── WalletServiceUnavailableException.java
│       │   │   │   └── dto/
│       │   │   │       ├── CreditDebitRequest.java
│       │   │   │       ├── CreditDebitResponse.java
│       │   │   │       └── InternalUserResponse.java
│       │   │   ├── config/
│       │   │   │   ├── OpenApiConfig.java
│       │   │   │   └── RestTemplateConfig.java
│       │   │   ├── controller/PaymentController.java
│       │   │   ├── dto/
│       │   │   │   ├── PaymentResponse.java
│       │   │   │   ├── TopUpRequest.java
│       │   │   │   ├── TransactionResponse.java
│       │   │   │   └── WithdrawalRequest.java
│       │   │   ├── entity/
│       │   │   │   ├── IdempotencyKey.java
│       │   │   │   ├── OutboxEvent.java
│       │   │   │   ├── PaymentStatus.java
│       │   │   │   ├── PaymentTransaction.java
│       │   │   │   └── PaymentType.java
│       │   │   ├── exception/GlobalExceptionHandler.java
│       │   │   ├── filter/CorrelationIdFilter.java
│       │   │   ├── outbox/OutboxPublisher.java
│       │   │   ├── repository/
│       │   │   │   ├── IdempotencyKeyRepository.java
│       │   │   │   ├── OutboxEventRepository.java
│       │   │   │   └── PaymentTransactionRepository.java
│       │   │   └── service/
│       │   │       ├── BankResponse.java
│       │   │       ├── IdempotencyStore.java
│       │   │       ├── MockBankApiClient.java
│       │   │       ├── OutboxEventWriter.java
│       │   │       └── PaymentService.java
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── logback-spring.xml
│       │       └── db/migration/
│       │           └── V1__create_payment_schema.sql
│       └── test/java/com/finflow/paymentservice/
│           └── PaymentServiceIntegrationTest.java
├── notification-service/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/finflow/notificationservice/
│       │   │   ├── NotificationServiceApplication.java
│       │   │   ├── config/
│       │   │   │   ├── KafkaConsumerConfig.java
│       │   │   │   └── OpenApiConfig.java
│       │   │   ├── consumer/
│       │   │   │   ├── PaymentCompletedConsumer.java
│       │   │   │   ├── PaymentFailedConsumer.java
│       │   │   │   └── TransferCompletedConsumer.java
│       │   │   ├── controller/NotificationController.java
│       │   │   ├── dto/NotificationResponse.java
│       │   │   ├── entity/
│       │   │   │   ├── Notification.java
│       │   │   │   └── NotificationType.java
│       │   │   ├── event/
│       │   │   │   ├── EventDeserializer.java
│       │   │   │   └── NotificationMessages.java
│       │   │   ├── exception/GlobalExceptionHandler.java
│       │   │   ├── filter/CorrelationIdFilter.java
│       │   │   ├── repository/NotificationRepository.java
│       │   │   └── service/
│       │   │       ├── MockNotificationSender.java
│       │   │       └── NotificationService.java
│       │   └── resources/
│       │       ├── application.yml
│       │       ├── logback-spring.xml
│       │       └── db/migration/
│       │           └── V1__create_notification_schema.sql
│       └── test/java/com/finflow/notificationservice/
│           └── NotificationServiceIntegrationTest.java
├── api-gateway/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/finflow/apigateway/
│       │   │   ├── ApiGatewayApplication.java
│       │   │   ├── filter/
│       │   │   │   ├── CorrelationIdGlobalFilter.java
│       │   │   │   ├── GatewayResponseWriter.java
│       │   │   │   ├── HeaderSanitizationFilter.java
│       │   │   │   ├── InternalPathBlockingFilter.java
│       │   │   │   ├── JwtAuthenticationFilter.java
│       │   │   │   └── RateLimitingFilter.java
│       │   │   └── security/JwtValidator.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── logback-spring.xml
│       └── test/java/com/finflow/apigateway/
│           ├── ApiGatewayApplicationTest.java
│           └── filter/
│               ├── HeaderSanitizationFilterTest.java
│               ├── InternalPathBlockingFilterTest.java
│               ├── JwtAuthenticationFilterTest.java
│               └── RateLimitingFilterTest.java
├── observability/
│   ├── grafana/
│   │   ├── dashboards/
│   │   │   └── finflow-overview.json
│   │   └── provisioning/
│   │       ├── dashboards/dashboard.yml
│   │       └── datasources/datasource.yml
│   └── prometheus/
│       └── prometheus.yml
└── load-test/
    └── k6-script.js
```
