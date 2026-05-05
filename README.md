# eTranzact Banking API

A production-grade banking REST API built with Spring Boot 4. Supports customer registration, JWT authentication with refresh token rotation, multi-currency accounts, PIN-protected transactions, idempotent financial operations, and full audit logging.

---

## Table of Contents

- [Tech Stack](#tech-stack)
- [Prerequisites](#prerequisites)
- [Quick Start](#quick-start)
- [Environment Variables](#environment-variables)
- [Architecture Overview](#architecture-overview)
- [Design Decisions](#design-decisions)
- [Assumptions](#assumptions)
- [API Overview](#api-overview)
- [Authentication Flow](#authentication-flow)
- [Transaction PIN](#transaction-pin)
- [Connecting to the Database](#connecting-to-the-database)
- [Running Tests](#running-tests)
- [Project Structure](#project-structure)
- [Security Notes](#security-notes)

---

## Tech Stack

| Layer | Technology |
|---|---|
| Runtime | Java 17, Spring Boot 4.0.6 (Spring Framework 7) |
| Database | PostgreSQL 17 |
| Migrations | Liquibase 5 |
| Security | Spring Security, JWT (HMAC-SHA256), BCrypt |
| Validation | Jakarta Bean Validation |
| Cache | Caffeine (idempotency + rate limiting) |
| Docs | SpringDoc OpenAPI 3 (Swagger UI) |
| Audit logging | Spring AOP + Outbox pattern |
| Containerisation | Docker + Docker Compose |
| Testing | JUnit 5, Mockito, MockMvc, TestContainers |
| Build | Maven |

---

## Prerequisites

- **Docker Desktop** (includes Docker Compose) — [install](https://docs.docker.com/desktop/)
- **Java 17+** (only needed if running tests or dev server locally)
- **Maven 3.9+** (only needed if running tests or dev server locally)

---

## Quick Start

### 1. Clone and configure

```bash
git clone <repo-url>
cd etranzact

# Copy the example env file and edit if needed
cp .env.example .env
```

The default `.env` values work out of the box for local Docker development — no edits required to get started.

### 2. Generate a strong JWT secret (recommended for real use)

```bash
openssl rand -hex 32
# paste the output as JWT_SECRET in .env
```

### 3. Start everything

```bash
docker compose up --build -d
```

This will:
- Pull and start PostgreSQL 17
- Build the Spring Boot JAR inside Docker (multi-stage Dockerfile)
- Run Liquibase migrations automatically on startup
- Start the API on port **8080**

### 4. Verify it is running

```bash
curl http://localhost:8080/actuator/health
# {"status":"UP"}
```

### 5. Open Swagger UI

```
http://localhost:8080/swagger-ui.html
```

### 6. Stop

```bash
docker compose down          # keeps database data
docker compose down -v       # also wipes the database volume
```

---

## Environment Variables

All variables live in `.env` (git-ignored). Never commit this file.

| Variable | Default | Description |
|---|---|---|
| `DB_NAME` | `banking_db` | Database name |
| `DB_USER` | `bankinguser` | Database user |
| `DB_PASSWORD` | `bankingpass` | Database password |
| `DB_PORT` | `5432` | PostgreSQL port inside Docker |
| `JWT_SECRET` | *(dev fallback in application.properties)* | HMAC-SHA256 signing key — **always override in production** |

> Docker exposes Postgres on host port **5433** to avoid conflict with any local PostgreSQL running on 5432.

---

## Architecture Overview

```
┌─────────────────────────────────────────────────────┐
│                   HTTP Client                        │
└────────────────────────┬────────────────────────────┘
                         │
              ┌──────────▼──────────┐
              │   RateLimitFilter   │  per-IP, per-endpoint (Caffeine)
              └──────────┬──────────┘
              ┌──────────▼──────────┐
              │ JwtAuthentication   │  validates Bearer token on every request
              │      Filter         │
              └──────────┬──────────┘
              ┌──────────▼──────────┐
              │     Controllers     │  AuthController, AccountController
              └──────────┬──────────┘
              ┌──────────▼──────────┐
              │ PinVerifyingAccount │  Decorator — verifies PIN before
              │      Service        │  delegating financial operations
              └──────────┬──────────┘
              ┌──────────▼──────────┐
              │  AccountServiceImpl │  Business logic, account lifecycle
              └──────────┬──────────┘
              ┌──────────▼──────────┐
              │ TransactionCommand  │  Command pattern — deposit / withdraw /
              │      Handler        │  transfer handled atomically
              └──────────┬──────────┘
              ┌──────────▼──────────┐
              │    Repositories     │  Spring Data JPA (PostgreSQL)
              └─────────────────────┘
```

**Key patterns:**

- **Command pattern** — `DepositCommand`, `WithdrawCommand`, `TransferCommand` handled by `TransactionCommandHandler`. Keeps transaction logic isolated and independently testable.
- **Decorator pattern** — `PinVerifyingAccountService` wraps `AccountServiceImpl`, intercepting every financial operation to verify the customer's PIN before delegating.
- **Cache-Aside (idempotency)** — Caffeine cache is checked first; on miss, the DB is the source of truth. Survives cache restarts without losing idempotency guarantees.
- **Outbox pattern** — `@Audited` AOP aspect writes an `OutboxEvent` inside the same database transaction; `OutboxEventProcessor` publishes it asynchronously, guaranteeing no audit record is lost.

---

## Design Decisions

**Balance stored in minor units** — `Account.balance` is a `Long` (e.g. 150000 = GHS 1,500.00). This eliminates floating-point precision loss entirely. `CurrencyUtils` converts between minor and major units, respecting per-currency decimal places (0 for JPY, 2 for GHS/USD, 3 for KWD).

**Pessimistic locking on financial operations** — Every deposit, withdrawal, and transfer acquires a `SELECT FOR UPDATE` lock via `findByIdWithLock`. Simpler and more correct than optimistic retry loops for financial mutations.

**Deadlock-free transfers** — Locks on two accounts are always acquired in ascending UUID order (`acquireLocksInOrder`). Prevents deadlocks when two concurrent transfers operate between the same two accounts in opposite directions.

**Optimistic locking as safety net** — `@Version` on `Account` ensures any bypass of pessimistic locking (e.g. a bulk update) throws `ObjectOptimisticLockingFailureException` (HTTP 409) rather than silently overwriting data.

**Refresh token rotation** — Login revokes all existing refresh tokens for the customer. Each refresh is single-use — the consumed token is immediately revoked and a new one is issued.

**Transaction PIN separate from login password** — A stolen JWT alone cannot move money. The attacker would also need the customer's BCrypt-hashed 4–6 digit PIN.

**Idempotency via Caffeine + DB** — Financial endpoints accept an optional `Idempotency-Key` header. Caffeine provides the fast path; the DB provides durability across restarts. Keys expire after 24 hours.

**Unified response envelope** — Every response, success or error, uses the same shape (see API Overview). No stack traces or internal class names ever reach the client.

**Soft delete for account closure** — `DELETE /api/v1/accounts/{id}` sets `status = CLOSED`. The account record, balance history, and audit trail are fully preserved — a regulatory requirement in financial systems.

**Stateless sessions** — `SessionCreationPolicy.STATELESS`. No server-side session, no sticky-session requirement, horizontally scalable.

---

## Assumptions

- A customer may hold multiple accounts (`SAVINGS` or `CHECKING`), each in a single currency.
- Cross-currency transfers are not supported — both accounts must share the same currency.
- A customer cannot transfer to their own account (same account number rejected).
- An account can only be closed when its balance is exactly zero.
- The transaction PIN must be set before any financial operation can be performed.
- Initial deposit on account creation is optional (defaults to zero) and does not require a PIN.
- JWT access tokens expire after 5 minutes. Refresh tokens are single-use and expire after 7 days.
- The default currency is GHS (Ghanaian Cedi). Any ISO 4217 three-letter code is accepted on account creation.
- Rate limits per IP per minute: 5 login attempts, 3 registrations, 10 financial operations.

---

## API Overview

Base URL: `http://localhost:8080/api/v1`

All responses use the same envelope:

```json
{
  "success": true,
  "code": "00",
  "message": "...",
  "data": { }
}
```

Errors:

```json
{
  "success": false,
  "code": "422",
  "message": "Insufficient funds"
}
```

Validation errors include a field-level breakdown:

```json
{
  "success": false,
  "message": "Validation failed",
  "errors": {
    "email": ["Invalid email format"],
    "amount": ["Deposit amount must be greater than 0"]
  }
}
```

### Authentication — `/api/v1/auth`

| Method | Endpoint | Auth | Description |
|---|---|---|---|
| POST | `/register` | Public | Register a new customer |
| POST | `/login` | Public | Login, receive access + refresh token |
| POST | `/refresh` | Public | Exchange refresh token for new access token |
| POST | `/logout` | Public | Revoke a refresh token |

### Accounts — `/api/v1/accounts`

All account endpoints require `Authorization: Bearer <token>`.

| Method | Endpoint | Description |
|---|---|---|
| POST | `/pin` | Set or update transaction PIN |
| POST | `/` | Create a new bank account |
| GET | `/` | List all accounts for the authenticated customer |
| GET | `/{id}` | Get account details and current balance |
| POST | `/{id}/deposit` | Deposit funds (PIN required) |
| POST | `/{id}/withdraw` | Withdraw funds (PIN required) |
| POST | `/{id}/transfer` | Transfer to another account (PIN required) |
| GET | `/{id}/transactions` | Paginated transaction history |
| DELETE | `/{id}` | Close account — soft delete, balance must be zero |

---

## Authentication Flow

### Register

```bash
curl -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "firstName": "Edward",
    "lastName": "Akorlie",
    "email": "edward@example.com",
    "password": "Secret1!"
  }'
```

Password rules: minimum 8 characters, at least 1 uppercase letter, 1 digit, 1 special character.

### Login

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "edward@example.com",
    "password": "Secret1!"
  }'
```

Response includes:
- `token` — access token (5 min), sent as `Authorization: Bearer <token>`
- `refreshToken` — single-use token used to obtain a new access token

### Refresh

```bash
curl -X POST http://localhost:8080/api/v1/auth/refresh \
  -H "Content-Type: application/json" \
  -d '{"refreshToken": "<your-refresh-token>"}'
```

Each refresh rotates the refresh token — the old one is immediately invalidated.

---

## Transaction PIN

Every deposit, withdrawal, and transfer requires a **4–6 digit transaction PIN**. Set it once after registration:

### Set PIN

```bash
curl -X POST http://localhost:8080/api/v1/accounts/pin \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{"pin": "1234", "confirmPin": "1234"}'
```

### Create an account

```bash
curl -X POST http://localhost:8080/api/v1/accounts \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "accountType": "SAVINGS",
    "initialDeposit": 100.00,
    "currency": "GHS"
  }'
```

Account types: `SAVINGS`, `CHECKING`. Currency: any ISO 4217 code (e.g. `GHS`, `USD`). Defaults to `GHS`.

### Deposit

```bash
curl -X POST http://localhost:8080/api/v1/accounts/<accountId>/deposit \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "amount": 50.00,
    "description": "Salary",
    "pin": "1234"
  }'
```

### Withdraw

```bash
curl -X POST http://localhost:8080/api/v1/accounts/<accountId>/withdraw \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "amount": 20.00,
    "description": "ATM",
    "pin": "1234"
  }'
```

### Transfer

```bash
curl -X POST http://localhost:8080/api/v1/accounts/<fromAccountId>/transfer \
  -H "Authorization: Bearer <token>" \
  -H "Content-Type: application/json" \
  -d '{
    "toAccountNumber": "ACC15FAF684B5DB4",
    "amount": 10.00,
    "description": "Rent",
    "pin": "1234"
  }'
```

### Idempotent requests

Add `Idempotency-Key: <uuid>` to any deposit, withdrawal, or transfer. Replaying the same key within 24 hours returns the original result without double-processing.

```bash
curl -X POST http://localhost:8080/api/v1/accounts/<accountId>/deposit \
  -H "Authorization: Bearer <token>" \
  -H "Idempotency-Key: 550e8400-e29b-41d4-a716-446655440000" \
  -H "Content-Type: application/json" \
  -d '{"amount": 50.00, "description": "Salary", "pin": "1234"}'
```

### Transaction history

```bash
curl "http://localhost:8080/api/v1/accounts/<accountId>/transactions?page=0&size=20" \
  -H "Authorization: Bearer <token>"
```

Returns a paginated response with `content`, `totalElements`, `totalPages`, `size`, and `number`. Default page size is 20, maximum is 100.

---

## Connecting to the Database

Docker's PostgreSQL is exposed on host port **5433** (not 5432) to avoid conflict with any local PostgreSQL installation.

| Setting | Value |
|---|---|
| Host | `127.0.0.1` |
| Port | `5433` |
| Database | `banking_db` |
| Username | `bankinguser` |
| Password | `bankingpass` |

**From terminal:**

```bash
PGPASSWORD=bankingpass psql -h 127.0.0.1 -p 5433 -U bankinguser -d banking_db
```

**From pgAdmin / DBeaver:** create a new connection using the values above. Use `127.0.0.1` as the host — not `localhost` — to force a TCP connection to Docker.

---

## Running Tests

Tests use TestContainers — Docker must be running. No separate database setup needed.

```bash
./mvnw test
```

**109 tests, 0 failures** across 6 categories:

| Package | Type | Tests | What is covered |
|---|---|---|---|
| `unit/` | Pure unit — no Spring, Mockito only | 31 | Currency conversion (GHS/USD/JPY/KWD), reference generation uniqueness |
| `service/` | Service unit — Mockito | 32 | Deposit/withdraw/transfer logic, PIN verification, idempotency, auth flows |
| `controller/` | Integration — MockMvc + TestContainers | 26 | All HTTP endpoints, happy paths, failure paths, validation |
| `integration/` | End-to-end flows — MockMvc + TestContainers | 5 | Auth lifecycle, account lifecycle, P2P transfer, transaction recording, idempotent deposit |
| `security/` | Security — MockMvc + TestContainers | 11 | No token, invalid token, malformed header, cross-customer 403 |
| `concurrency/` | Concurrency — TestRestTemplate + TestContainers | 2 | 10 concurrent withdrawals (double-spend prevention), concurrent transfers |

---

## Project Structure

```
src/
├── main/
│   ├── java/com/etranzact/etranzact/
│   │   ├── audit/              # @Audited annotation + AOP aspect + OutboxEvent
│   │   ├── command/            # DepositCommand, WithdrawCommand, TransferCommand
│   │   │                       # + TransactionCommandHandler (command pattern)
│   │   ├── config/             # SecurityConfig, JwtProperties, OpenAPI config
│   │   ├── controller/         # AuthController, AccountController
│   │   ├── domain/
│   │   │   ├── entity/         # Customer, Account, Transaction, RefreshToken,
│   │   │   │                   # AuditLog, IdempotencyKey, OutboxEvent
│   │   │   ├── enums/          # AccountType, AccountStatus, TransactionType
│   │   │   └── specification/  # AccountSpecifications (JPA Specification)
│   │   ├── dto/
│   │   │   ├── request/        # RegisterRequest, LoginRequest, CreateAccountRequest,
│   │   │   │                   # DepositRequest, WithdrawalRequest, TransferRequest,
│   │   │   │                   # SetPinRequest, RefreshTokenRequest
│   │   │   └── response/       # ApiResponse, AuthResponse, AccountResponse,
│   │   │                       # TransactionResponse
│   │   ├── exception/          # Custom exceptions + GlobalExceptionHandler
│   │   ├── filter/             # RateLimitFilter (Caffeine, per-IP)
│   │   ├── infrastructure/
│   │   │   └── cache/          # IdempotencyCache (Caffeine)
│   │   ├── mapper/             # AccountMapper (entity → response DTO)
│   │   ├── repository/         # JPA repositories for all entities
│   │   ├── security/           # JwtTokenProvider, JwtAuthenticationFilter,
│   │   │                       # UserDetailsServiceImpl
│   │   ├── service/            # AccountService, AuthService, RefreshTokenService,
│   │   │   │                   # ServiceContext
│   │   │   ├── decorator/      # PinVerifyingAccountService
│   │   │   ├── impl/           # AccountServiceImpl, AuthServiceImpl,
│   │   │   │                   # RefreshTokenServiceImpl
│   │   │   └── outbox/         # OutboxEventProcessor
│   │   └── util/               # CurrencyUtils, ReferenceGenerator, IpUtils
│   └── resources/
│       ├── application.properties
│       ├── application-dev.properties
│       ├── application-prod.properties
│       └── db/changelog/       # Liquibase migrations (001–008)
└── test/
    ├── unit/                   # CurrencyUtilsTest, ReferenceGeneratorTest
    ├── service/                # AccountServiceTest, AuthServiceTest,
    │                           # PinVerifyingAccountServiceTest
    ├── controller/             # AccountControllerTest, AuthControllerTest
    ├── integration/            # BankingFlowIntegrationTest
    ├── security/               # SecurityTest
    └── concurrency/            # ConcurrencyTest
```

---

## Security Notes

- Passwords and transaction PINs are hashed with **BCrypt** — never stored in plain text
- JWT tokens are signed with **HMAC-SHA256**
- Refresh tokens are **single-use** — rotated on every refresh, all tokens revoked on login
- Cross-customer account access returns **403 Forbidden**, not 404, to prevent account enumeration
- Balances are stored in **minor currency units** (e.g. pesewas for GHS) to avoid floating-point errors
- All primary keys are **UUIDs** — sequential integer IDs are never exposed
- Rate limits per IP per minute: 5 logins, 3 registrations, 10 token refreshes, 10 financial operations → HTTP 429
- HTTP security headers on every response: `HSTS`, `X-Frame-Options: DENY`, `Content-Security-Policy: default-src 'none'`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`
- The `.env` file is git-ignored — commit `.env.example` with safe placeholder values instead
