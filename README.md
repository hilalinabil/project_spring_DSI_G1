# TicketFlow

TicketFlow is an event ticketing platform built as a **Spring Boot / Spring Cloud microservices** system with an **Angular 21** front end. Users browse published events, book seats, pay with a simulated card, receive tickets and check them in at the venue. Each business domain runs as an independent service with its own database. All services run in Docker containers, and their configuration is centralized in a Git repository. Calls between services are protected by circuit breakers, and services exchange domain events through Kafka using a transactional outbox.

> Academic project for the *Architecture microservices* course (Pr. AHAIDOUS, 2026/2027), built against the TicketFlow *cahier des charges* and the course labs TP1 to TP6.

> New here? See [`TESTING_AND_USAGE.md`](TESTING_AND_USAGE.md) for step-by-step instructions to start the stack, open the front end, use each role, and test the API end to end.

---

## Table of contents

- [Architecture](#architecture)
- [Tech stack](#tech-stack)
- [Services and ports](#services-and-ports)
- [Project structure](#project-structure)
- [Getting started](#getting-started)
- [Centralized configuration](#centralized-configuration)
- [API reference](#api-reference)
- [Booking saga and lifecycle](#booking-saga-and-lifecycle)
- [Service-to-service communication (OpenFeign)](#service-to-service-communication-openfeign)
- [Circuit breakers (Resilience4j)](#circuit-breakers-resilience4j)
- [Messaging (Kafka)](#messaging-kafka)
- [Databases](#databases)
- [Front end (Angular)](#front-end-angular)
- [Testing and CI](#testing-and-ci)
- [Security (Keycloak)](#security-keycloak)
- [Docker setup](#docker-setup)
- [Known limitations](#known-limitations)
- [Roadmap](#roadmap)

---

## Architecture

```mermaid
flowchart LR
    Browser([Browser / Angular :4200])
    Client([curl / API client])
    KC[Keycloak :8180]
    GW[API Gateway :8080]
    EU[Discovery Server<br/>Eureka :8761]
    CFG[Config Server :8888]
    GH[(ticketFlow-config<br/>GitHub)]

    CUS[customer-service :8081]
    EVT[event-service :8082]
    BKG[booking-service :8083]
    NOT[notification-service :8084]
    PAY[payment-service :8085]
    TKT[ticket-service :8086]

    KAF[[Kafka 4.0 KRaft<br/>kafka:9092]]
    DB[(MySQL 8.4<br/>6 databases)]

    Browser -->|OIDC + REST| KC
    Browser -->|REST| GW
    Client -->|REST| GW
    GW -. JWKS .-> KC

    GW -->|lb://| CUS
    GW -->|lb://| EVT
    GW -->|lb://| BKG
    GW -->|lb://| PAY
    GW -->|lb://| TKT
    GW -->|lb://| NOT

    BKG -->|OpenFeign + CB| CUS
    BKG -->|OpenFeign + CB| EVT

    BKG -->|outbox| KAF
    PAY -->|outbox| KAF
    KAF -->|events| BKG
    KAF -->|events| EVT
    KAF -->|events| PAY
    KAF -->|events| TKT
    KAF -->|events| NOT

    CUS --> DB
    EVT --> DB
    BKG --> DB
    PAY --> DB
    TKT --> DB
    NOT --> DB

    GH -.-> CFG
    CFG -.config.-> GW
    CFG -.config.-> CUS
    CFG -.config.-> EVT
    CFG -.config.-> BKG
    CFG -.config.-> PAY
    CFG -.config.-> TKT
    CFG -.config.-> NOT

    GW -.register/lookup.-> EU
    CUS -.register.-> EU
    EVT -.register.-> EU
    BKG -.register/lookup.-> EU
    PAY -.register.-> EU
    TKT -.register.-> EU
    NOT -.register.-> EU
```

There are four main flows:

| Flow | Path |
|---|---|
| **Configuration** | GitHub → Config Server :8888 → every client service at startup |
| **Discovery** | Every service registers with Eureka :8761; the gateway and Feign clients resolve names through it |
| **Business traffic** | Client → API Gateway :8080 → business service. Internal calls go service to service through Feign (behind circuit breakers), never through the gateway |
| **Events** | booking-service and payment-service write domain events to their outbox in the same transaction as the business change; a relay publishes them to Kafka; consumers update their own databases and de-duplicate with an inbox |

---

## Tech stack

| Area | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4.0.8 |
| Cloud | Spring Cloud 2025.1.3 (Gateway Server WebFlux, Netflix Eureka, Config, OpenFeign, CircuitBreaker Resilience4j) |
| Messaging | Apache Kafka 4.0 (KRaft, no ZooKeeper), Spring for Apache Kafka, shared outbox/inbox library |
| Persistence | Spring Data JPA, Hibernate (`ddl-auto: update`), MySQL 8.4; H2 in backend tests |
| Front end | Angular 21 (standalone components, signals), `angular-auth-oidc-client` (OIDC + PKCE), Vitest |
| Build | Maven multi-module (`ticketflow-parent`, 11 modules) with the Maven wrapper; npm for the front end |
| Containers | Docker (multi-stage images), Docker Compose |
| CI | GitHub Actions: Maven `verify`, Angular build + tests, Compose file validation |

---

## Services and ports

| Service | Port | Published on host | Role |
|---|---|---|---|
| `api-gateway` | 8080 | yes (public entry point) | Single entry point, explicit routes only; validates Keycloak tokens; forwards identity headers; Swagger UI |
| `keycloak` | 8080 (8180 on host) | yes | Identity provider (OIDC), realm `ticketflow` |
| `discovery-server` | 8761 | `127.0.0.1` only | Eureka service registry and dashboard |
| `config-server` | 8888 | no | Serves configuration from the GitHub config repo |
| `customer-service` | 8081 | no | Customer accounts, profiles and Keycloak-user resolution |
| `event-service` | 8082 | no | Event catalogue, publication, seat inventory and reservations |
| `booking-service` | 8083 | no | Bookings and their lifecycle (reserve, pay, expire, cancel); Feign to customer/event; outbox events |
| `notification-service` | 8084 | no | Consumes booking and payment events, stores and "sends" notifications (logged), lists a customer's notifications |
| `payment-service` | 8085 | no | Simulated card payments and refunds; consumes booking events, publishes payment events |
| `ticket-service` | 8086 | no | Issues one ticket per seat when a booking is confirmed; check-in at the venue |
| `mysql` | 3306 | `127.0.0.1` only | One server, one database per business service |
| `kafka` | 9092 (internal), 9094 (host), 9093 (controller) | 9094 on `127.0.0.1` only | Single Kafka broker + KRaft controller |
| `kafka-init` | – | no | One-shot container: creates the topics and their `.dlt`, then exits `0` |
| `mysql-init` | – | no | One-shot container: creates the databases and users (also on an existing volume), then exits `0` |

Business services can only be reached through the gateway. MySQL, Eureka and Kafka's host listener are bound to `127.0.0.1`, so they're reachable from the developer's machine but not from the network. The Angular dev server runs locally on `http://localhost:4200` (not in Compose).

---

## Project structure

```
ticketFlow/
├── pom.xml                          # ticketflow-parent (BOM, 11 modules)
├── docker-compose.yml               # whole backend stack
├── .env.example                     # template for secrets (copy to .env)
├── .dockerignore
├── config/                          # READ-ONLY snapshot of ticketFlow-config (see config/README.md)
├── docker/
│   ├── mysql/init/01-create-databases.sh   # creates the 6 databases and their users
│   ├── kafka/create-topics.sh              # run by kafka-init: creates topics + .dlt (idempotent)
│   └── keycloak/ticketflow-realm.json      # imported realm, demo users and clients
├── docs/
│   └── kafka-cli.md                 # Kafka CLI cheat sheet for this stack
├── frontend/                        # Angular 21 application (own README.md)
├── libs/
│   ├── ticketflow-messaging/        # shared outbox, inbox, Kafka envelope, error handler/DLT
│   └── ticketflow-web/              # Caller argument resolver, ownership checks, OpenAPI defaults
├── services/
│   ├── api-gateway/
│   ├── config-server/
│   ├── discovery-server/
│   ├── customer-service/
│   ├── event-service/
│   ├── booking-service/
│   ├── notification-service/
│   ├── payment-service/
│   └── ticket-service/
└── .github/workflows/ci.yml         # backend + frontend + compose validation
```

The source of truth for runtime configuration is the **separate repository** `ticketFlow-config` (branch `main`). `config/` in this repository is a read-only snapshot for reviewers; the Config Server still reads the GitHub repository specified by `CONFIG_GIT_URI`. See [`config/README.md`](config/README.md).

### Layout of a business service

The services follow the same layered structure:

```
com.ticketflow.<service>/
├── controller/     REST controllers: DTOs in and out, ownership checks via Caller
├── dto/            Java records: validated requests, responses, event payloads
├── entity/         JPA entities; they never leave the service layer
├── repository/     Spring Data JPA repositories
├── mapper/         hand-written entity <-> DTO mappers
├── messaging/      Kafka listeners, topic names, event payload builders
├── service/        service interfaces
│   └── impl/       service implementations
├── exception/      domain exceptions + global exception handler
└── client/         (booking-service) Feign clients, error decoder, circuit breaker config
```

- **DTOs everywhere:** entities are never returned by the API.
- **No shared DTO module:** each service owns its records and copies of remote contracts.
- **`libs/ticketflow-messaging`:** auto-configured outbox, inbox, envelope reader and Kafka error handler shared by producers and consumers.
- **`libs/ticketflow-web`:** `Caller` resolves the trusted identity headers set by the gateway and enforces ownership/admin rules; shared OpenAPI defaults.

---

## Getting started

### Prerequisites

- Docker and Docker Compose
- JDK 21 (only to build or run services outside Docker)
- Node `^20.19`, `^22.12` or `>=24` (for the Angular front end)
- Access to the `ticketFlow-config` GitHub repository

### 1. Configure secrets

```bash
cp .env.example .env
```

Fill in `.env` with real values: the MySQL root password, the per-service database passwords, the Keycloak admin password and `CONFIG_GIT_URI` (the **GitHub URL** of the config repo). Optionally set `CONFIG_GIT_USERNAME` / `CONFIG_GIT_TOKEN` for a private repository. `.env` is git-ignored and must never be committed.

> ⚠️ `CONFIG_GIT_URI` must be the GitHub URL. Never point it at a local clone with a `file:` URI: the Config Server clones and resets that folder and could erase unpushed commits.

### 2. Start the stack

```bash
docker compose up -d --build
docker compose ps        # wait until every container is "healthy" (kafka-init/mysql-init: "Exited (0)")
```

Startup order is enforced with health checks:

```
mysql ─► mysql-init ─┬─► event-service, booking-service, payment-service,
                     │     ticket-service, notification-service
config-server ─► discovery-server ─► customer-service, event-service
                                 └─► booking-service, payment-service, ticket-service,
                                     notification-service
kafka ─► kafka-init (topics + .dlt) ─► notification-service, payment-service, ticket-service
keycloak + customer-service ─► api-gateway
```

`booking-service` deliberately does **not** wait for Kafka: bookings keep working when the broker is down, and events wait in the outbox (see [Messaging](#messaging-kafka)). Services that only consume or both produce/consume (`payment`, `ticket`, `notification`) wait for `kafka-init` so their listeners start after the topics exist; their outbox producers still do not require Kafka to be reachable at request time.

### 3. Check that it's running

- Eureka dashboard: <http://localhost:8761>. `CUSTOMER-SERVICE`, `EVENT-SERVICE`, `BOOKING-SERVICE`, `PAYMENT-SERVICE`, `TICKET-SERVICE`, `NOTIFICATION-SERVICE` and `API-GATEWAY` should be **UP**. Config Server and Keycloak are intentionally not registered.
- Gateway routes: `curl http://localhost:8080/actuator/gateway/routes`
- Kafka topics: `docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list`
- Circuit breakers: `docker compose exec booking-service curl -s localhost:8083/actuator/circuitbreakers`
- Swagger UI: <http://localhost:8080/swagger-ui.html>

### 4. Run the Angular front end

```bash
cd frontend
npm install
npm start            # http://localhost:4200, proxies /api/** to the gateway
```

Demo accounts (Keycloak, realm `ticketflow`): `alice` / `alice123` (customer), `staff` / `staff123` (check-in), `admin` / `admin123` (manage events). Test card: `4242 4242 4242 4242`, any future expiry, any CVC; numbers ending in `0002` are declined (insufficient funds) and `0069` expired. See [`frontend/README.md`](frontend/README.md).

### 5. Stop

```bash
docker compose down        # keeps the MySQL, Kafka and Keycloak data volumes
docker compose down -v     # also deletes the databases, Kafka data and Keycloak data
```

### Running a service outside Docker

MySQL is published on `127.0.0.1:3306` and Kafka on `127.0.0.1:9094`, so a service can run locally against the Dockerized infrastructure:

```bash
export DB_USERNAME=<service user> DB_PASSWORD=<service password>
./mvnw -pl services/event-service spring-boot:run
```

All hosts default to `localhost` (`CONFIG_SERVER_URL`, `EUREKA_URL`, `DB_HOST`, and `KAFKA_BOOTSTRAP_SERVERS` → `localhost:9094`), so no extra settings are needed locally.

---

## Centralized configuration

Every client service keeps only three settings locally: its name, the config import and the Git label. Everything else (ports, datasource, JPA, routes, Feign timeouts, circuit breakers, Kafka, topics) comes from the `ticketFlow-config` repository through the Config Server.

```yaml
spring:
  application:
    name: event-service
  config:
    import: "configserver:${CONFIG_SERVER_URL:http://localhost:8888}"
  cloud:
    config:
      label: main
```

- The import has **no `optional:` prefix**, so a service refuses to start if its configuration can't be loaded.
- Host names use placeholders with `localhost` defaults, so the same configuration works inside Docker and on the host.
- **No secrets** are stored in the config repo. Passwords are referenced as `${DB_PASSWORD}` and come from the environment.
- `customer-service` follows the same pattern as every other service; Docker Compose only sets `CONFIG_SERVER_URL=http://config-server:8888` (no local config override).

### Inspect what the Config Server serves

From inside the Docker network, or with config-server running locally:

```bash
curl http://localhost:8888/event-service/default/main
curl http://localhost:8888/customer-service/dev/main   # "dev" profile
```

### Refresh a value without restarting

```bash
# 1. change ticketflow.message in customer-service.yaml in ticketFlow-config, commit and push
# 2. ask the running instance to reload its configuration
curl -X POST http://localhost:8081/actuator/refresh
curl http://localhost:8081/api/config/message
```

Only `@RefreshScope` beans pick up the change. Structural settings (ports, datasources, routes, circuit breakers, Kafka clients) still need a restart.

---

## API reference

All public endpoints are called through the gateway at `http://localhost:8080`. Except for the public event catalogue and `/actuator/health`/Swagger, every request needs a Keycloak access token (`Authorization: Bearer <token>`). The gateway validates it and forwards trusted identity headers to the services; ownership ("is this mine?") is enforced by each service from those headers.

| Area | Who can call |
|---|---|
| `GET /api/events`, `GET /api/events/{id}` | public (published events only; ADMIN sees drafts/closed) |
| Event management (`POST`, `PATCH`) | `ADMIN` |
| Customer `me` endpoints | authenticated user |
| Customers list/create/delete | `ADMIN` |
| Bookings, payments, notifications, tickets (`MY`, pay, list) | owner; `ADMIN` may pass `customerId` |
| Ticket check-in | `STAFF` or `ADMIN` |
| Everything else under `/api/**` | authenticated |

### Customers: `/api/customers`

| Method | Path | Description |
|---|---|---|
| GET | `/api/customers/me` | Current user's profile (created on first use) |
| PUT | `/api/customers/me` | Update the current user's profile |
| POST | `/api/customers` | Create a customer (`ADMIN`) → `201` + `Location` |
| GET | `/api/customers?page=0&size=20` | List customers (`ADMIN`), paginated |
| GET | `/api/customers/{id}` | Get one customer (owner or `ADMIN`) |
| PUT | `/api/customers/{id}` | Update a customer (owner or `ADMIN`) |
| DELETE | `/api/customers/{id}` | Delete a customer (`ADMIN`) |

Emails are unique regardless of letter case (duplicate → `409`). Page size is 1 to 50, otherwise `400`.

### Events: `/api/events`

| Method | Path | Description |
|---|---|---|
| POST | `/api/events` | Create an event in `DRAFT` status (`ADMIN`) → `201` + `Location` |
| GET | `/api/events?page=0&size=20` | List published events; `ADMIN` may add `status=DRAFT` or `CLOSED` |
| GET | `/api/events/{id}` | Get a published event (`404` if missing or not published); `ADMIN` sees any |
| PATCH | `/api/events/{id}/publish` | `DRAFT` → `PUBLISHED` (`ADMIN`) |
| PATCH | `/api/events/{id}/close` | `PUBLISHED` → `CLOSED` (`ADMIN`) |

Invalid status transitions return `409`. Drafts are never visible publicly.

### Bookings: `/api/bookings`

| Method | Path | Description |
|---|---|---|
| POST | `/api/bookings` | Create a booking → `201` + `Location` (body: `{"eventId":1,"quantity":2}`) |
| GET | `/api/bookings/{id}` | Get one booking (owner or `ADMIN`) |
| POST | `/api/bookings/{id}/cancel` | Cancel a booking → `200` (owner or `ADMIN`) |
| GET | `/api/bookings?page=0&size=20` | Caller's bookings; `ADMIN` may pass `customerId` |

A booking creation:

| Case | Response |
|---|---|
| Valid booking | `201`, status `PENDING_PAYMENT`, price snapshot and total; `BookingCreated` written to the outbox |
| Unknown customer / event | `404` |
| Event not published (also if closed between the check and the reservation) | `409` |
| Not enough seats | `409` (seats unchanged) |
| Quantity outside 1 to 10 | `400` |
| event-service or customer-service unavailable | `503` (after bounded retries, or immediately if the circuit is open) |
| Kafka unavailable | still `201`: the event waits in the outbox and is published when Kafka is back |

### Payments: `/api/payments`

| Method | Path | Description |
|---|---|---|
| GET | `/api/payments/bookings/{bookingId}` | Payment of a booking (owner or `ADMIN`) |
| POST | `/api/payments/bookings/{bookingId}/pay` | Pay a booking (`200`; `402` declined; `409` not payable) |
| GET | `/api/payments?page=0&size=20` | Caller's payments; `ADMIN` may pass `customerId` |

Payment request: `{"cardHolder":"Alice Martin","cardNumber":"4242424242424242","expiry":"12/30","cvc":"123"}`.

### Tickets: `/api/tickets`

| Method | Path | Description |
|---|---|---|
| GET | `/api/tickets?bookingId={id}` | Tickets of one booking (owner, `STAFF` or `ADMIN`) |
| GET | `/api/tickets?page=0&size=20` | Caller's tickets; `ADMIN` may pass `customerId` |
| GET | `/api/tickets/{code}` | Look up a ticket code (owner, `STAFF` or `ADMIN`) |
| POST | `/api/tickets/{code}/check-in` | Admit a ticket (`STAFF` or `ADMIN`); `VALID` → `USED`, `409` if already used or void |

Ticket codes are 12 alphanumeric characters.

### Notifications: `/api/notifications`

| Method | Path | Description |
|---|---|---|
| GET | `/api/notifications?page=0&size=20` | Caller's notifications; `ADMIN` may pass `customerId` |

### Internal endpoints (not routed by the gateway)

Used only service-to-service. They return `404` when called through `:8080`.

| Service | Method | Path | Description |
|---|---|---|---|
| customer-service | GET | `/internal/customers/{id}` | Existence/contact lookup used by booking-service |
| customer-service | POST | `/internal/customers/resolve` | Map a Keycloak user (`subject`, `email`) to a customer, created on first use; concurrent first requests are handled via `409` + gateway retry |
| event-service | GET | `/internal/events/{id}` | Status, available seats and price |
| event-service | POST | `/internal/events/{id}/reservations` | Reserve seats atomically, keyed by `bookingId` (idempotent) → `409` if not enough seats or not published |

### Error format

Every service returns structured errors with no stack traces:

```json
{
  "status": 409,
  "error": "Conflict",
  "message": "not enough seats",
  "path": "/api/bookings",
  "timestamp": "2026-11-15T21:00:00Z"
}
```

---

## Booking saga and lifecycle

```
POST /api/bookings
  │
  ├─ Feign: customer exists, event exists and is PUBLISHED
  ├─ DB tx: booking saved as RESERVING (id now exists, used as idempotency key)
  ├─ Feign: event-service reserves seats for bookingId
  │     ├─ success ─► DB tx: PENDING_PAYMENT + BookingCreated in outbox ─► "waiting for payment"
  │     └─ refusal/failure ─► DB tx: CANCELLED + BookingCancelled in outbox
  │
  └─ later:
       payment.succeeded ─► DB tx: CONFIRMED + BookingConfirmed in outbox
       timeout / customer cancel ─► DB tx: CANCELLED + BookingCancelled in outbox
```

- Seats are reserved in event-service **keyed by the booking id**, so a retried reservation never reserves twice. A reservation that succeeded but timed out is released when booking-service cancels the booking and `BookingCancelled` is delivered (no compensation over HTTP, so an open circuit cannot block it).
- A booking not paid within `ticketflow.booking.payment-timeout` (15 min, with a 2 min grace for in-flight payments) is cancelled by `BookingExpiryJob`. A booking stuck in `RESERVING` after a crash is cancelled after `reserving-timeout` (2 min).
- Each state change is one short database transaction that also writes its event to the **outbox**; the relay publishes it to Kafka. Consumers de-duplicate with an **inbox** table and send poison messages to `<topic>.dlt`.
- `BookingCancelled` makes event-service release the seats, payment-service cancel/refund, and ticket-service void the tickets.

Statuses: `RESERVING`, `PENDING_PAYMENT`, `CONFIRMED`, `CANCELLED`. Cancellation reasons: `CUSTOMER`, `PAYMENT_TIMEOUT`, `RESERVATION_FAILED`, `RESERVATION_REFUSED`.

---

## Service-to-service communication (OpenFeign)

`booking-service` declares two Feign clients, located through Eureka by service name (there is no hard-coded URL and the calls don't go through the gateway):

```java
@FeignClient(name = "event-service")
public interface EventClient { ... }        // /internal/events/...

@FeignClient(name = "customer-service")
public interface CustomerClient { ... }     // GET /internal/customers/{id}
```

- **Error mapping:** a custom `ErrorDecoder` turns remote `404` and `409` responses into domain exceptions. Connection errors, timeouts and remote `5xx` become `503`. A remote error is never turned into a success.
- **Timeouts** (in `booking-service.yaml`): `connectTimeout: 2000 ms`, `readTimeout: 3000 ms`.
- **Bounded retries:** idempotent remote calls (GETs and the reservation keyed by `bookingId`) are tried at most twice (`ticketflow.booking.remote-attempts: 2`, backoff 300 ms) on technical failures. Business answers (`404`/`409`) and an open circuit are never retried.
- **Circuit breakers:** every Feign call runs inside its client's circuit breaker, see the [next section](#circuit-breakers-resilience4j).
- **No database transaction during remote calls:** `BookingServiceImpl.create()` is not transactional; each step is its own short transaction in `BookingTransitions`.
- **No HTTP compensation:** cancellation is persisted and announced through the outbox; event-service releases seats when it consumes `BookingCancelled`.

### Atomic seat reservation

`event-service` reserves seats with a single conditional SQL update:

```sql
UPDATE event
SET available_seats = available_seats - :quantity
WHERE id = :id AND status = 'PUBLISHED' AND available_seats >= :quantity
```

If no row is updated, the reservation is refused, so the seat count can never go negative. Reservations are recorded in `seat_reservations` keyed by booking id: repeating a reservation for the same booking is a no-op, and releasing a cancelled booking uses the stored quantity (idempotent). Concurrency tests send parallel one-seat reservations against a 10-seat event: exactly 10 succeed.

---

## Circuit breakers (Resilience4j)

booking-service wraps its Feign calls in Resilience4j circuit breakers (`spring.cloud.openfeign.circuitbreaker.enabled`, group mode). When a dependency keeps failing, the breaker **opens**: later calls are rejected immediately with `503`, without waiting for timeouts and without loading the failing service. After a pause, a few trial calls decide whether it closes again.

### One breaker per dependency

There are exactly two breakers, named after the Feign clients: **`event-service`** and **`customer-service`**. A customer-service outage never blocks calls to event-service, and the reverse.

> Group mode alone is not enough. Spring Cloud OpenFeign still names breakers **per method** (e.g. `EventClientgetEventLong`); the group only shares their configuration and thread pool. With per-method breakers, failed `getEvent` calls would open one breaker while `reserveSeats` kept calling a dead service. `client/FeignCircuitBreakerConfig` therefore names each breaker after its Feign client.

### Settings (`booking-service.yaml`, both breakers)

| Setting | Value | Meaning |
|---|---|---|
| `sliding-window-type` / `sliding-window-size` | `COUNT_BASED` / 10 | The failure rate is computed over the last 10 calls |
| `minimum-number-of-calls` | 5 | No decision before 5 calls |
| `failure-rate-threshold` | 50 % | At or above it → OPEN |
| `wait-duration-in-open-state` | 10 s | Time spent OPEN before trial calls are allowed |
| `permitted-number-of-calls-in-half-open-state` | 3 | Trial calls in HALF_OPEN; all good → CLOSED |
| time limiter `timeout-duration` | 4 s | Above Feign's 3 s read timeout, so Feign's own timeout fires first |

**What counts as a failure:** only technical problems. These are connection refused, connect or read timeouts (`feign.RetryableException`), remote `5xx` or "no instance registered" (`ServiceUnavailableException`), and time limiter timeouts.

**What never opens the circuit:** business answers. An unknown event or customer (`404`), a DRAFT event or not enough seats (`409`), and validation errors are configured as `ignore-exceptions`. They are neither failures nor successes for the breaker.

There is **no fallback that pretends success.** No fake event is returned, and no booking is created or confirmed while a dependency is down: the client gets a `503`.

### Observe it

The endpoints are internal: booking-service's port isn't published and the gateway doesn't route `/actuator/**` for it.

```bash
# State, failure rate and call counts of each breaker
docker compose exec booking-service curl -s localhost:8083/actuator/circuitbreakers

# Recent events: errors, state transitions, rejected calls
docker compose exec booking-service curl -s localhost:8083/actuator/circuitbreakerevents/event-service

# Health shows the state of each breaker (components.circuitBreakers)
docker compose exec booking-service curl -s localhost:8083/actuator/health
```

The health status stays `UP` when a breaker is OPEN. An open breaker means a *dependency* is down: booking-service itself still answers (fast `503`s, reads of existing bookings), and reporting `DOWN` would mark its container unhealthy for nothing.

> resilience4j-spring-boot3's own health indicator targets Spring Boot 3 packages and is silently skipped on Boot 4, so booking-service ships its own (`client/CircuitBreakersHealthIndicator`).

---

## Messaging (Kafka)

### Broker

One Kafka 4.0 node in **KRaft** mode (broker and controller in one process, no ZooKeeper), image `apache/kafka:4.0.0`, running as the non-root user `appuser`. Its data lives in the named volume `kafka-data`, so topics and messages survive `restart` and `down`/`up`.

| Listener | Address | Used by |
|---|---|---|
| `PLAINTEXT` | `kafka:9092` | Containers on the `ticketflow` network |
| `EXTERNAL` | `localhost:9094` | The host only (published on `127.0.0.1`) |
| `CONTROLLER` | `:9093` | KRaft quorum, internal, not published |

The services read `spring.kafka.bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS:localhost:9094}` from the shared `application.yaml`; Docker Compose sets `KAFKA_BOOTSTRAP_SERVERS=kafka:9092`.

### Topics

Created at startup by the one-shot `kafka-init` container (`docker/kafka/create-topics.sh`, `--if-not-exists`). Automatic topic creation is disabled, so a misspelled topic name fails instead of creating a new topic.

| Topic (3 partitions, RF 1) | Producer | Consumers |
|---|---|---|
| `ticketflow.booking.created` | booking-service | payment-service (opens payment), notification-service |
| `ticketflow.booking.confirmed` | booking-service | ticket-service (issues tickets), notification-service |
| `ticketflow.booking.cancelled` | booking-service | event-service (releases seats), payment-service (cancels/refunds), ticket-service (voids), notification-service |
| `ticketflow.payment.succeeded` | payment-service | booking-service (confirms booking), notification-service |
| `ticketflow.payment.failed` | payment-service | notification-service |
| `ticketflow.payment.refunded` | payment-service | notification-service |

Every topic also has a `<topic>.dlt` dead-letter topic (1 partition). **Key convention:** every message is keyed by `bookingId`, so all events of one booking go to the same partition and are consumed in order.

### Outbox and inbox (`libs/ticketflow-messaging`)

- **Transactional outbox:** each state-changing transaction also inserts an `outbox_events` row (`OutboxWriter.append`, `Propagation.MANDATORY`). The business change and its event commit or roll back together.
- **Relay:** `OutboxRelay` runs on a schedule (default every 1 s, batch of 100), locks unpublished rows with `SELECT ... FOR UPDATE SKIP LOCKED`, sends them in id order and marks them published. Delivery is **at least once**: a crash after Kafka ack and before commit resends the same `eventId`. On the first failure the batch stops and retries next run; rows are kept and cleaned after 7 days (`retention`).
- **Envelope:** every message is a JSON `EventEnvelope` with a unique `eventId` (UUID), `type`, `version`, `occurredAt` and service-owned `payload`. No Spring type headers.
- **Inbox:** consumers that must not repeat side effects call `Inbox.firstDelivery(consumer, messageId)` inside their own transaction; `processed_messages` has a unique key `(consumer, messageId)`, so duplicate or redelivered events are skipped durably.
- **Retries + DLT:** `DeadLetterErrorHandlerFactory` retries a failing listener in place with exponential backoff (`maxRetries: 6`, initial 1 s, multiplier 2, max 30 s), then copies the record to `<topic>.dlt` with the error headers. An `InvalidMessageException` (unreadable JSON, wrong type, missing required field) goes straight to the DLT. Consumers with no transactional side effect still use the shared inbox/DLT plumbing where applicable.

### Try it

```bash
docker compose logs -f notification-service | grep -E "Notification sent|Duplicate|dead"

# Consumer lag per partition (0 = up to date)
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server kafka:9092 --describe --group notification-service

# See messages on a topic (with keys)
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic ticketflow.booking.created \
  --from-beginning --property print.key=true
```

### CLI cheat sheet

[`docs/kafka-cli.md`](docs/kafka-cli.md) has the TP6 commands adapted to this stack. It covers listing and describing topics, a keyed console producer, consumers with partition, offset and key, consumer groups and lag, offset reset, `kafka-get-offsets.sh`, and access from the host.

---

## Databases

One MySQL 8.4 server (container `mysql`) hosts one database per business service. Each database has its own user, with privileges **only** on that database:

| Database | Owner service | User |
|---|---|---|
| `customer_db` | customer-service | `customer_user` |
| `event_db` | event-service | `event_user` |
| `booking_db` | booking-service | `booking_user` |
| `payment_db` | payment-service | `payment_user` |
| `ticket_db` | ticket-service | `ticket_user` |
| `notification_db` | notification-service | `notification_user` |

- The databases and users are created at the first start by `docker/mysql/init/01-create-databases.sh`, which reads passwords from the environment. `mysql-init` re-runs it on every `up` so an existing volume gets newly added databases.
- No service reads another service's database. Data from another domain is fetched through REST, or received as Kafka events.
- Outbox (`outbox_events`) and inbox (`processed_messages`) tables live in each service's own database alongside its business tables.
- Schema management: Hibernate `ddl-auto: update`.
- Data is stored in a named Docker volume and survives `docker compose down`.

---

## Front end (Angular)

The Angular 21 app lives in [`frontend/`](frontend/README.md). It uses standalone components and signals, talks only to the API gateway (`/api`, proxied by `ng serve`), and authenticates with Keycloak using the authorization code flow + PKCE (public client `ticketflow-web`).

| Path | Who | What |
|---|---|---|
| `/` | everyone | Published events |
| `/events/:id` | everyone (booking: signed in) | Event details, book seats |
| `/bookings` | customer | My bookings |
| `/bookings/:id` | owner | Status, payment deadline, card payment, tickets, cancellation |
| `/tickets` | customer | My tickets (codes to show at the entrance) |
| `/notifications` | customer | Booking and payment notifications |
| `/profile` | customer | Contact details (`/api/customers/me`) |
| `/admin/events` | `ADMIN` | Create drafts, publish, close sales |
| `/staff/check-in` | `STAFF`, `ADMIN` | Look up a ticket code and admit |

Roles only shape the UI (menus, route guards). The gateway and the services enforce them.

```bash
cd frontend
npm install
npm start            # http://localhost:4200
npm run build        # production bundle in dist/frontend
npm test -- --watch=false
```

---

## Testing and CI

Backend:

```bash
./mvnw clean verify
```

- 149 JUnit tests are executed across the modules (153 `@Test` methods are declared). Tests run without Docker, the Config Server, MySQL or a Kafka broker: each client has a test configuration with no config import and uses **H2**. Kafka listeners are tested with `spring-kafka-test` embedded Kafka where needed.
- Service tests (Mockito, mocked Feign clients in booking), controller tests (MockMvc), repository tests including concurrent seat reservation.
- **Booking saga:** success, unknown customer/event, event not published, not enough seats, dependency down (`503`), bounded retry of idempotent calls, reservation refused, compensation via `BookingCancelled`, own-booking creation, expiry job cancelling unpaid and stuck bookings.
- **Circuit breakers:** `FeignCircuitBreakerTest` runs the real Feign clients, LoadBalancer and Resilience4j against a local stub server. It checks that `404`/`409` don't count as failures, the breaker opens after the 5th technical failure and rejects the next call without a network call (`503`), a customer-service outage doesn't affect the event-service breaker, and HALF_OPEN → CLOSED after successful trial calls.
- **Messaging/outbox:** envelope + outbox/inbox tests; `BookingCreated` is written in the same transaction as the booking, the relay publishes it with the documented JSON and key, a duplicate is skipped via the inbox, a malformed message goes to the DLT, and a publish failure is retried from the outbox without failing the booking.
- **Gateway security:** JWT validation and role rules; identity headers from clients are stripped; the two concurrent first requests of a user are resolved with a `409` retry.

Frontend:

```bash
cd frontend
npm test -- --watch=false
```

- Vitest unit tests for formatting helpers, role extraction, and the check-in page error flow (`src/**/*.spec.ts`).

CI (`.github/workflows/ci.yml`) runs on every push and pull request:

1. **Backend:** `./mvnw -B -ntp verify`
2. **Frontend:** `npm ci`, `npm run build`, `npm test -- --watch=false`
3. **Compose config:** copies `.env.example` to `.env` and runs `docker compose config --quiet`

---

## Security (Keycloak)

Keycloak (<http://localhost:8180>, realm `ticketflow`) is imported from `docker/keycloak/ticketflow-realm.json`:

| User | Password | Roles |
|---|---|---|
| alice, bob | alice123, bob123 | `CUSTOMER` |
| staff | staff123 | `CUSTOMER`, `STAFF` |
| admin | admin123 | `CUSTOMER`, `ADMIN` |

Demo passwords only. Self-registration is open and every new user is a `CUSTOMER`.

- The **gateway** is an OAuth2 resource server: it checks the token's signature (realm JWKS), issuer, audience `ticketflow-api` and expiry, and applies role rules: the event catalogue is public, managing it is `ADMIN`, ticket check-in is `STAFF`/`ADMIN`, everything else under `/api/**` needs a login. CORS allows `http://localhost:4200`.
- It **strips any `X-User-Id` / `X-Customer-Id` / `X-User-Roles` header sent by the client** and sets them from the token (`IdentityHeadersFilter`). The customer id comes from customer-service (`POST /internal/customers/resolve`): a user's first authenticated request creates their customer profile, or links an existing one with the same email. If two concurrent first requests race, the loser gets `409`; the gateway retries once and then caches the customer id.
- Each service checks **ownership** from those headers (`libs/ticketflow-web`, `Caller`): a customer only sees and changes their own bookings, payments, tickets and notifications; an `ADMIN` can pass `customerId`.
- Services are not published outside the Docker network, so the identity headers can only come from the gateway. Secrets live only in `.env`; the config repo contains placeholders.
- Internal endpoints (`/internal/**`) and booking-service's actuator endpoints aren't routed by the gateway.
- Kafka messages carry ids and amounts, no personal data. The broker is local, single-node, `PLAINTEXT` with no auth/TLS (development only).
- Containers don't run as root. Gateway routes are explicit; discovery-based automatic routing is disabled.

Get a token (direct grant, for local testing; the browser app uses authorization code + PKCE):

```bash
TOKEN=$(curl -s http://localhost:8180/realms/ticketflow/protocol/openid-connect/token \
  -d grant_type=password -d client_id=ticketflow-web -d username=alice -d password=alice123 \
  | jq -r .access_token)

curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/customers/me
curl -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"eventId":1,"quantity":2}' http://localhost:8080/api/bookings
curl -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"cardHolder":"Alice Martin","cardNumber":"4242424242424242","expiry":"12/30","cvc":"123"}' \
  http://localhost:8080/api/payments/bookings/1/pay
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/tickets?bookingId=1"
```

## API documentation

Swagger UI: <http://localhost:8080/swagger-ui.html>. Pick a service in the top bar; **Authorize** logs in with Keycloak (client `ticketflow-web`, PKCE). Each service describes only its public `/api/**` endpoints; the gateway routes `/docs/{service}/v3/api-docs` to them.

---

## Docker setup

Every Spring service uses the same **two-stage Dockerfile** (`services/<service>/Dockerfile`, built from the repository root; BuildKit is required and is the default in modern Docker/Compose):

1. **Build stage** (JDK 21 + Maven wrapper): builds only this module (and the shared libraries it needs) with `./mvnw -pl services/<service> -am -Dmaven.test.skip=true package`. The Maven repository is mounted as a BuildKit cache (`--mount=type=cache,target=/root/.m2,sharing=locked`), so dependencies are downloaded once and shared by all service images instead of being re-downloaded per image.
2. **Run stage** (JRE 21 only): contains only the built jar, with no sources and no build tools.

Security and operations:

- 🔒 **Non-root:** service containers run as user `ticketflow` (UID/GID `10001`). Kafka and kafka-init run as the image's `appuser` (UID `1000`).
- ❤️ **Health checks:** `HEALTHCHECK` on `/actuator/health`, and `kafka-broker-api-versions.sh` for Kafka. Compose uses `depends_on: condition: service_healthy` (and `service_completed_successfully` for init containers) to start services in order.
- 📌 **Pinned images**, no `latest` (`mysql:8.4`, `apache/kafka:4.0.0`, Keycloak, `eclipse-temurin:21.0.9_10-*`).
- 🧠 **Container-aware JVM** (`-XX:MaxRAMPercentage`).
- One internal Docker network. Only the gateway and Keycloak are exposed publicly.

> When a new Maven module is added, every Dockerfile needs one extra `COPY` line for its `pom.xml`, because the Maven reactor needs all module POMs. There are 11 modules today (2 shared libraries + 9 services); 9 Dockerfiles exist (libraries are not runnable services).

---

## Known limitations

- **Outbox relay holds a transaction while sending to Kafka.** Rows are locked and published inside one batch transaction; a slow broker can hold row locks and a database connection for the `sendTimeout` of each row. A claim-then-send design (short transaction to claim, send outside, short transaction to mark) would be safer under load.
- **Reservation cancellation is capped, not exact.** `EventRepository.releaseSeats` clamps `availableSeats` at `capacity` instead of failing loudly; a bug or duplicate release that would exceed capacity is silently hidden. Releases are otherwise idempotent via `seat_reservations`.
- **Cancellation is not restricted by event/check-in state.** A `CONFIRMED` booking can be cancelled by its owner even after the event started or tickets were checked in; a policy check (refuse after event start / used ticket) is missing.
- **Notification channel failures are only logged.** `NotificationService` stores the notification but a failing channel does not retry or mark it failed; the current channel is a log line.
- **Single Kafka broker, no security.** Replication factor 1, no fault tolerance, `PLAINTEXT` listeners with no auth/TLS. Local development only.
- **Schema managed by Hibernate (`ddl-auto: update`).** Versioned migrations (Flyway) are recommended for production.
- **No dead-letter replay tooling.** Poison messages land in `<topic>.dlt` and can be inspected/replayed with Kafka CLI, but there is no admin UI or automated redrive.
- **Demo credentials in the Keycloak realm export.** Intentional for the academic demo; rotate/remove for any real deployment.
- **Frontend coverage is small.** Vitest covers helpers and the check-in error flow; deeper component/e2e tests are still to add.
- **NO `/api/v1` versioning.** API paths are currently unversioned.

---

## Roadmap

Based on the TicketFlow *cahier des charges*:

- [x] API Gateway with explicit routes (TP1)
- [x] Service discovery with Eureka (TP2)
- [x] Centralized configuration with Config Server and GitHub (TP3)
- [x] Customer, Event and Booking services
- [x] OpenFeign communication between booking, event and customer services (TP4)
- [x] Docker Compose, MySQL with one database per service, non-root containers, health checks
- [x] Resilience4j circuit breakers, one per Feign client (TP5)
- [x] Kafka in KRaft mode, TicketFlow topics, CLI cheat sheet (TP6)
- [x] `BookingCreated` event and a Notification Service (idempotent consumer)
- [x] Transactional outbox, dead-letter topic, durable de-duplication
- [x] More domain events (`BookingConfirmed`, `BookingCancelled`, payment events)
- [x] Bounded, idempotent retries
- [x] Keycloak (OIDC/JWT): authentication, roles, identity from the token
- [x] Simulated Payment Service and Ticket Service
- [x] Booking expiry and cancellation
- [x] OpenAPI documentation (Swagger UI on the gateway)
- [x] Angular web front end
- [ ] AI Assistant Service and MCP Tool Server, with a Telegram bot
- [ ] `/api/v1` versioning
