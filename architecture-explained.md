# TicketFlow: components and where they live in the code

How the building blocks work and the exact files where each one is configured: Config Server, Eureka, API Gateway, Keycloak security, OpenFeign, circuit breakers, Kafka, outbox/inbox messaging, payments, tickets and the Angular front end.

## Path shortcuts

| Prefix | Real location |
|---|---|
| `booking/` | `services/booking-service/src/main/java/com/ticketflow/bookingservice/` |
| `event/` | `services/event-service/src/main/java/com/ticketflow/eventservice/` |
| `customer/` | `services/customer-service/src/main/java/com/ticketflow/customerservice/` |
| `payment/` | `services/payment-service/src/main/java/com/ticketflow/paymentservice/` |
| `ticket/` | `services/ticket-service/src/main/java/com/ticketflow/ticketservice/` |
| `notification/` | `services/notification-service/src/main/java/com/ticketflow/notificationservice/` |
| `gateway/` | `services/api-gateway/src/main/java/com/ticketflow/api_gateway/` |
| `messaging/` | `libs/ticketflow-messaging/src/main/java/com/ticketflow/messaging/` |
| `web/` | `libs/ticketflow-web/src/main/java/com/ticketflow/web/` |
| `config/` | snapshot of the external `ticketFlow-config` repo (canonical repo on GitHub) |
| `frontend/` | `frontend/src/app/` |

A Spring component appears in up to three places:

1. **A dependency in `pom.xml`** — adds the library.
2. **An annotation or a Java class** — switches the feature on or customizes it.
3. **YAML settings** — tune it; runtime YAML lives in `ticketFlow-config`.

---

## 1. The project components

The Maven reactor (`pom.xml`) has 11 modules: 2 shared libraries and 9 services.

| Module | Role | Key dependencies | Switched on by |
|---|---|---|---|
| `libs/ticketflow-messaging` | shared outbox, inbox, envelope reader, Kafka error handler/DLT | Spring Kafka, JPA, Jackson | `@AutoConfiguration` in `MessagingAutoConfiguration` |
| `libs/ticketflow-web` | `Caller` identity/ownership checks, OpenAPI defaults | Spring Web, validation | `WebAutoConfiguration`, `OpenApiAutoConfiguration` |
| `config-server` | serves every service's YAML from GitHub | `spring-cloud-config-server` | `@EnableConfigServer`, `ConfigServerApplication` |
| `discovery-server` | Eureka registry | `spring-cloud-starter-netflix-eureka-server` | `@EnableEurekaServer`, `DiscoveryServerApplication` |
| `api-gateway` | single public entry point (:8080), JWT validation, CORS, Swagger UI | gateway webflux, security resource server, oauth2 jose, springdoc | `SecurityConfig`, `IdentityHeadersFilter`, `CustomerResolver` |
| `customer-service` | customers, profile, Keycloak user resolution | web, JPA, eureka-client, config, `ticketflow-web` | `@SpringBootApplication` |
| `event-service` | events, seat inventory, reservations, release on cancellation | web, JPA, eureka-client, config, kafka, `ticketflow-messaging`, `ticketflow-web` | `@SpringBootApplication`; listener `BookingCancelledListener` |
| `booking-service` | booking saga; Feign to customer/event; outbox producer; payment listener | + OpenFeign, Resilience4j, Kafka, `ticketflow-messaging`, `ticketflow-web` | `@EnableFeignClients`, `PaymentSucceededListener`, scheduled `BookingExpiryJob` |
| `notification-service` | consumes booking/payment events, stores notifications, lists them | web, JPA, kafka, `ticketflow-messaging`, `ticketflow-web` | `TicketflowListeners`, `NotificationController` |
| `payment-service` | simulated card payments/refunds; listens to booking events, publishes payment events | web, JPA, kafka, `ticketflow-messaging`, `ticketflow-web` | `BookingListeners`, `PaymentController` |
| `ticket-service` | issues tickets on booking confirmation, voids on cancellation, check-in | web, JPA, kafka, `ticketflow-messaging`, `ticketflow-web` | `BookingListeners`, `TicketController` |

Versions are set once in the root `pom.xml`: Spring Boot `4.0.8`, Spring Cloud `2025.1.3`, springdoc `3.0.3`, Java 21.

Infrastructure in `docker-compose.yml`: **MySQL** (6 databases), **Kafka** (KRaft), **Keycloak** (OIDC), plus one-shot `mysql-init` and `kafka-init`.

```
                       GitHub (ticketFlow-config)
                                │
        ┌──── config-server :8888 ── config ──► every client service
        │
        │   Keycloak :8180 ◄── OIDC (PKCE) ── Angular :4200 / curl
        │            ▲ JWKS / issuer check
        ▼            │
 client ──► api-gateway :8080 ──(Eureka)──► discovery-server :8761
                 │
     ┌───────────┼───────────┬───────────┬──────────────┐
     ▼           ▼           ▼           ▼              ▼
 customer     event       booking     payment        ticket      notification
 :8081        :8082       :8083       :8085          :8086       :8084
     │           │           │           │              │             │
  customer_db event_db  booking_db  payment_db     ticket_db  notification_db
                 ▲           │
                 │ Feign+CB  │ outbox
                 └───────────┘
                             │
                  Kafka topics + .dlt ── events ──► all consumers
```

---

## 2. Config Server: how configuration works

**Idea:** services don't carry settings (port, database, timeouts…). At startup each one **downloads** them from the Config Server, which reads a Git repo on GitHub.

### Server side

| What | Where |
|---|---|
| switched on | `services/config-server/.../ConfigServerApplication.java`, `@EnableConfigServer` |
| port 8888 | `services/config-server/src/main/resources/application.yaml` |
| which Git repo | same file: `uri: ${CONFIG_GIT_URI}`, loaded from `.env` (`optional:file:.env[.properties]`) |
| branch `main`, clone at startup | same file: `default-label: main`, `clone-on-start: true` |

### Client side (every other service)

Each client's local `application.yaml` contains only three settings, for example `services/booking-service/src/main/resources/application.yaml`:

```yaml
spring:
  application:
    name: booking-service
  config:
    import: "configserver:${CONFIG_SERVER_URL:http://localhost:8888}"
  cloud:
    config:
      label: main
```

There is no `optional:` prefix, so **a service refuses to start** if it cannot load its config.

### What comes back from the config repo

| File (in `ticketFlow-config`, snapshot in `config/`) | Content | Used by |
|---|---|---|
| `application.yaml` | shared: Eureka URL, `prefer-ip-address`, Kafka bootstrap/serializers/producer settings, topic names | every client |
| `api-gateway.yaml` | port, routes, Keycloak JWK/issuer/audience, CORS, Swagger UI, actuator exposure | api-gateway |
| `customer-service.yaml` | port 8081, `customer_db`, JPA, refresh actuator, `ticketflow.message` | customer-service |
| `customer-service-dev.yaml` | overrides `ticketflow.message` when the `dev` profile is active | customer-service (`dev`) |
| `event-service.yaml` | port 8082, `event_db`, disables outbox relay (consumer only) | event-service |
| `booking-service.yaml` | port 8083, `booking_db`, Feign timeouts, Resilience4j rules, timers/retries | booking-service |
| `payment-service.yaml` | port 8085, `payment_db` | payment-service |
| `ticket-service.yaml` | port 8086, `ticket_db`, disables outbox relay | ticket-service |
| `notification-service.yaml` | port 8084, `notification_db`, disables outbox relay | notification-service |

**Rule:** file name = `spring.application.name` + `.yaml`; `application.yaml` is merged into everyone.

### Secrets

The config repo never contains passwords. It writes `password: ${DB_PASSWORD}`; the value comes from the environment that `docker-compose.yml` sets from `.env` (e.g. `DB_PASSWORD: ${BOOKING_DB_PASSWORD}`).

### Startup timeline

```
1. booking-service starts
2. reads local application.yaml: "I am booking-service, config at config-server:8888"
3. GET http://config-server:8888/booking-service/default/main
4. config-server answers with booking-service.yaml + application.yaml (from GitHub)
5. service starts on port 8083 with datasource, Feign, Kafka, Resilience4j settings
```

`docker-compose.yml` sets `CONFIG_SERVER_URL: http://config-server:8888` for every client, including customer-service (no special local override anymore). Outside Docker the `localhost:8888` default is used.

**See it:** `docker compose exec config-server curl -s localhost:8888/booking-service/default/main`

---

## 3. Eureka: how services find each other

**Idea:** containers get changing IPs. Every service registers its name and IP in Eureka, and callers ask Eureka by name.

### Server: discovery-server

| What | Where |
|---|---|
| switched on | `DiscoveryServerApplication`, `@EnableEurekaServer` |
| port 8761 | `services/discovery-server/src/main/resources/application.yml` |
| doesn't register itself or fetch the registry | same file |
| dashboard | <http://localhost:8761> |

discovery-server does not use the Config Server; its settings are local.

### Clients

| What | Where |
|---|---|
| library | `spring-cloud-starter-netflix-eureka-client` in each client `pom.xml` |
| where Eureka is | `config/application.yaml`: `defaultZone: ${EUREKA_URL:http://localhost:8761/eureka/}` |
| register by IP | same file: `prefer-ip-address: true` |
| `EUREKA_URL` in Docker | `docker-compose.yml` (`http://discovery-server:8761/eureka/`) |

No annotation is needed; the classpath library registers the service under `spring.application.name` (e.g. `BOOKING-SERVICE`).

### Who asks Eureka?

1. **The gateway:** `uri: lb://event-service` resolves the service through Eureka.
2. **booking-service's Feign clients:** `@FeignClient(name = "event-service")` has no URL, so it resolves the name through Eureka.

`lb` = load balancer: with two event-service instances, requests alternate.

```
event-service starts ──"I'm EVENT-SERVICE at 172.18.0.7:8082"──► Eureka
booking-service: "where is event-service?" ──► Eureka ──► "172.18.0.7:8082"
booking-service ──HTTP──► 172.18.0.7:8082/internal/events/5
```

**See it:** `curl -s -H 'Accept: application/json' localhost:8761/eureka/apps | jq '.applications.application[].name'`

---

## 4. API Gateway and security

**Idea:** the only public door (port 8080). It validates Keycloak tokens, applies coarse role rules, removes spoofed identity headers, then forwards by path/role to the right service with `lb://` through Eureka.

Runtime settings are in `config/api-gateway.yaml`; Java code is in `gateway/security/`:

| Component | Role |
|---|---|
| `SecurityConfig` | reactive security filter chain: CSRF off (stateless bearer tokens), CORS `http://localhost:4200`, JWT resource server, role rules, Keycloak `realm_access.roles` → `ROLE_*` |
| `IdentityHeadersFilter` | strips any client-supplied `X-User-Id` / `X-Customer-Id` / `X-User-Roles`; after authentication sets them from the JWT and resolved customer id |
| `CustomerResolver` | maps JWT subject/email to a customer id via `POST /internal/customers/resolve`; caches it in memory; retries once on `409` (concurrent first login) |

### Routes (`config/api-gateway.yaml`)

| Route id | Predicate | Target | Notes |
|---|---|---|---|
| `customer-service` | `/api/customers/**` | `lb://customer-service` | |
| `event-service` | `/api/events/**` | `lb://event-service` | internal `/internal/**` not routed → 404 |
| `booking-service` | `/api/bookings/**` | `lb://booking-service` | |
| `payment-service` | `/api/payments/**` | `lb://payment-service` | |
| `ticket-service` | `/api/tickets/**` | `lb://ticket-service` | |
| `notification-service` | `/api/notifications/**` | `lb://notification-service` | |
| `*-service-docs` | `/docs/{service}/v3/api-docs` | each service `/v3/api-docs` | for Swagger UI |

`discovery.locator.enabled: false`: only these routes exist. `PreserveHostHeader` keeps `Host: localhost:8080` so `Location` headers point to the gateway. Every response gets `X-Served-By: api-gateway`.

### Role rules (`SecurityConfig`)

- `OPTIONS /**`, `/actuator/health/**`, `/actuator/info`, Swagger/OpenAPI docs: public.
- `GET /api/events`, `/api/events/**`: public (catalogue).
- `/api/events/**` other methods: `ADMIN`.
- `/api/customers/me`: authenticated.
- `GET /api/customers`, `POST /api/customers`, `DELETE /api/customers/**`: `ADMIN`.
- `POST /api/tickets/*/check-in`: `STAFF` or `ADMIN`.
- `/api/**` (everything else): authenticated.
- `.anyExchange()`: `ADMIN` (gateway actuator routes).

Ownership ("is this my booking/ticket/notification?") is enforced by each service via `web/Caller` from the trusted headers. `CallerArgumentResolver` reads them, `Caller.requireOwnerOrAdmin`, `callerScope`, etc. throw `AuthenticationRequiredException` / `ForbiddenException` mapped by `CallerExceptionHandler`.

### Keycloak

`docker/keycloak/ticketflow-realm.json` defines realm `ticketflow`, public client `ticketflow-web` with redirect URIs for `http://localhost:4200/*` and `http://localhost:8080/swagger-ui/*` (PKCE), demo users `alice`, `bob`, `staff`, `admin`, and roles `CUSTOMER`, `STAFF`, `ADMIN`. The gateway checks signature via JWKS, issuer (`http://localhost:8180/realms/ticketflow`, internal JWKS in Docker) and audience `ticketflow-api`.

---

## 5. OpenFeign: service-to-service calls

Only **booking-service** uses Feign.

| What | Where |
|---|---|
| library | `services/booking-service/pom.xml`, `spring-cloud-starter-openfeign` |
| switched on | `booking/BookingServiceApplication`, `@EnableFeignClients` |
| event client | `booking/client/EventClient.java` (GET `/internal/events/{id}`, POST `/internal/events/{id}/reservations`) |
| customer client | `booking/client/CustomerClient.java` (GET `/internal/customers/{id}`) |
| remote DTO copies | `booking/client/dto/` |
| remote error → exception | `booking/client/FeignErrorDecoder.java` |
| timeouts | `config/booking-service.yaml` (`connect-timeout: 2000`, `read-timeout: 3000`) |
| retry loop | `BookingServiceImpl.remote()` (`ticketflow.booking.remote-attempts: 2`, `retry-backoff: 300ms`) |
| circuit breaker naming | `booking/client/FeignCircuitBreakerConfig.java` |
| breaker health | `booking/client/CircuitBreakersHealthIndicator.java` |

### Where they are called

`booking/service/impl/BookingServiceImpl.java`:

```
remote("customer-service", () -> customerClient.getCustomer(customerId))
remote("event-service",    () -> eventClient.getEvent(eventId))
remote("event-service",    () -> eventClient.reserveSeats(eventId, new SeatsRequest(bookingId, quantity)))
```

There is **no HTTP release endpoint** anymore: cancellations write `BookingCancelled` to the outbox and event-service releases seats when it consumes it.

### On one call

```
eventClient.getEvent(5)
  → Feign builds GET /internal/events/5
  → LoadBalancer asks Eureka for "event-service" → 172.18.0.7:8082
  → wrapped by circuit breaker "event-service" (section 6)
  → HTTP call, connect timeout 2 s, read timeout 3 s
  → 200: JSON → EventResponse record
  → error: FeignErrorDecoder:
        404 → RemoteNotFoundException
        409 → RemoteConflictException
        5xx / connection / timeout → ServiceUnavailableException → 503
```

Feign itself never retries (`Retryer.NEVER_RETRY`). Booking retries only idempotent remote calls (GETs and reservation keyed by booking id) on technical failures, at most twice; business answers (`404`/`409`) and an open circuit are not retried. The reservation is idempotent in event-service via `seat_reservations(booking_id)`.

### Atomic seat reservation

`EventRepository.reserveSeats` is one conditional update:

```sql
UPDATE event
SET available_seats = available_seats - :quantity
WHERE id = :id AND status = 'PUBLISHED' AND available_seats >= :quantity
```

`EventServiceImpl.reserve` stores a `SeatReservation(bookingId, eventId, quantity)` in the same transaction; repeating the same booking id returns the same result without reserving twice. `releaseBooking` is idempotent and marks the reservation released.

---

## 6. Circuit breakers (Resilience4j)

**Idea:** if a dependency keeps failing, stop calling it for a while and answer `503` immediately. After a pause, trial calls decide whether to close again.

```
CLOSED ──(5+ calls, ≥50 % failed)──► OPEN ──(wait 10 s)──► HALF_OPEN ──(3 calls OK)──► CLOSED
 normal                         reject at once          a few test calls              back to normal
                                                              │ a failure
                                                              └────────► OPEN again
```

| What | Where |
|---|---|
| library | `services/booking-service/pom.xml`, `spring-cloud-starter-circuitbreaker-resilience4j` |
| wrap every Feign call | `config/booking-service.yaml`, `spring.cloud.openfeign.circuitbreaker.enabled: true`, `group.enabled: true` |
| one breaker per service | `booking/client/FeignCircuitBreakerConfig.java` names each breaker after its Feign client (`event-service`, `customer-service`) |
| rules | `config/booking-service.yaml` `resilience4j.circuitbreaker.configs.remote-service` and `instances` |
| time limit | `resilience4j.timelimiter`, 4 s (above Feign's 3 s) |
| exceptions → 503 | `BookingServiceImpl.once()/translate()` and `GlobalExceptionHandler` |
| breaker state in health | `booking/client/CircuitBreakersHealthIndicator.java` |
| actuator exposure | `config/booking-service.yaml` (`health,info,circuitbreakers,circuitbreakerevents`) |

### Rules (`config/booking-service.yaml`)

| Setting | Value |
|---|---|
| `sliding-window-size` | last 10 calls |
| `minimum-number-of-calls` | decide after 5 calls |
| `failure-rate-threshold` | open at 50 % failures |
| `wait-duration-in-open-state` | 10 s |
| `permitted-number-of-calls-in-half-open-state` | 3 trial calls |
| `record-exceptions` | `RetryableException`, `ServiceUnavailableException`, `TimeoutException` |
| `ignore-exceptions` | `RemoteNotFoundException`, `RemoteConflictException`, Feign 404/400, validation |
| instances | `event-service`, `customer-service` |

### Why `FeignCircuitBreakerConfig` exists

By default Spring creates one breaker **per method** (`EventClientgetEventLong`, `EventClientreserveSeatsLong`). With per-method breakers, failed `getEvent` calls would open only that breaker while `reserveSeats` kept calling a dead service. `FeignCircuitBreakerConfig` returns the Feign client name, so all methods of a client share one breaker.

### How a failure reaches the user

| Exception | Meaning | User sees |
|---|---|---|
| `CallNotPermittedException` | breaker OPEN, nothing sent | `503 "... (circuit breaker open) ..."` immediately |
| `RetryableException` / `TimeoutException` | down or too slow | `503 "... is unavailable ..."` after bounded retry (except open circuit) |
| `RemoteNotFoundException` / `RemoteConflictException` | business answer | mapped to 404 / 409 |

There is **no fallback** that fakes success: a booking is never created if a dependency is down. Compensation is persisted and sent through Kafka, so an open circuit cannot prevent seat release.

**See it:** `docker compose exec booking-service curl -s localhost:8083/actuator/circuitbreakers | jq`

---

## 7. Kafka: asynchronous events and the outbox

**Idea:** business state changes and their messages must not diverge. Each state-changing transaction writes an event row to `outbox_events`; a relay publishes it to Kafka afterwards. Consumers de-duplicate with a `processed_messages` inbox and dead-letter poison messages.

### Broker (`docker-compose.yml`)

| What | Value |
|---|---|
| image / mode | `apache/kafka:4.0.0`, KRaft (no ZooKeeper), non-root `appuser` |
| listeners | `PLAINTEXT` :9092 containers, `EXTERNAL` :9094 host (`127.0.0.1`), `CONTROLLER` :9093 internal |
| auto topic creation | disabled (`KAFKA_AUTO_CREATE_TOPICS_ENABLE: "false"`) |
| topic setup | one-shot `kafka-init` runs `docker/kafka/create-topics.sh` |
| producer defaults | `config/application.yaml`: String serializers, `acks: all`, idempotence, `max.block.ms: 5000`, `request.timeout.ms: 5000`, `delivery.timeout.ms: 10000` |
| consumer defaults | `auto-offset-reset: earliest`, String deserializers |

Topics created: `ticketflow.booking.created`, `booking.confirmed`, `booking.cancelled`, `payment.succeeded`, `payment.failed`, `payment.refunded` — each 3 partitions, RF 1, plus `<topic>.dlt` (1 partition). Key = `bookingId`, so all events of one booking stay ordered in one partition.

### Shared library (`libs/ticketflow-messaging`)

| Class | Role |
|---|---|
| `EventEnvelope<P>` | JSON envelope: `eventId` (UUID of the message, used for dedup), `type`, `version`, `occurredAt`, `payload` |
| `OutboxWriter` | `append(topic, key, envelope)`; `@Transactional(propagation = MANDATORY)` so it must join the business transaction |
| `OutboxEvent` | entity `outbox_events`: messageId, type, topic, messageKey, `@Lob` payload, createdAt, publishedAt, attempts, lastError |
| `OutboxRelay` | scheduled every 1 s (`interval`), batch 100, locks unpublished rows `FOR UPDATE SKIP LOCKED`, sends in id order, marks published; stops batch on first failure; retains published rows 7 days (cleanup cron) |
| `Inbox` / `ProcessedMessage` | `firstDelivery(consumer, messageId)` inside the consumer transaction; unique key `(consumer, message_id)` makes duplicates a no-op |
| `EnvelopeReader` | parses JSON into `EventEnvelope<P>` with the consumer's payload record, validates type, throws `InvalidMessageException` on unreadable/wrong-type/missing data |
| `DeadLetterErrorHandlerFactory` | `DefaultErrorHandler`: in-place retry, exponential backoff 1 s ×2 up to 30 s, max 6 retries, then publish to `<topic>.dlt`; `InvalidMessageException` goes straight to DLT |
| `MessagingAutoConfiguration` | auto-configures the above, error handler, Kafka listener container factory, outbox health indicator; outbox relay only when `ticketflow.messaging.outbox.enabled=true` (default) |
| `MessagingProperties` | `ticketflow.messaging.outbox.*` (enabled, batch-size, send-timeout, retention, interval, initial-delay, cleanup-cron) and `.consumer.*` (backoff, max-retries, dead-letter-suffix) |

### Producers and consumers by service

| Service | Outbox producer of | Kafka listeners |
|---|---|---|
| booking-service | `BookingCreated`, `BookingConfirmed`, `BookingCancelled` (`BookingTransitions`, `BookingEvents`, `BookingTopics`) | `PaymentSucceededListener` → confirms paying booking; duplicate/invalid handled via inbox/DLT |
| payment-service | `PaymentSucceeded`, `PaymentFailed`, `PaymentRefunded` (`PaymentService`, `PaymentEvents`) | `BookingListeners` on `booking.created` (opens payment) and `booking.cancelled` (cancels/refunds) |
| event-service | none (`outbox.enabled: false`) | `BookingCancelledListener` → idempotent seat release |
| ticket-service | none (`outbox.enabled: false`) | `BookingListeners` on `booking.confirmed` (issue one ticket per seat) and `booking.cancelled` (void tickets) |
| notification-service | none (`outbox.enabled: false`) | `TicketflowListeners` on all booking/payment events; stores notification with inbox dedup |
| customer-service | none | none |

Message example:

```json
{"eventId":"<uuid of this message>","type":"BookingCreated","version":1,"occurredAt":"…",
 "payload":{"bookingId":44,"eventId":17,"customerId":30,"quantity":3,"totalPrice":450.00}}
```

`payload.eventId` (if present) is a domain id; top-level `eventId` is the message id used by the inbox.

### Why key = bookingId

Same key → same partition → events for one booking are consumed in order. The relay stops a batch on first failure so later events for the same key are not published before an earlier failed one.

**See it:** `docker compose logs -f notification-service | grep "Notification sent"` and the [Kafka CLI cheat sheet](docs/kafka-cli.md).

---

## 8. Notification, payment and ticket services

### notification-service

- `NotificationController` (`GET /api/notifications`) lists the caller's notifications (owner or ADMIN), backed by `notification_db` (notifications + processed_messages inbox).
- `TicketflowListeners` consumes booking and payment topics, stores a `Notification` with type and message, and "sends" it through `NotificationChannel` (`LogChannel` logs it today).
- Malformed messages go to `.dlt`; duplicates are skipped via the inbox.

### payment-service

- `PaymentController`: `GET /api/payments/bookings/{bookingId}`, `POST /api/payments/bookings/{bookingId}/pay`, `GET /api/payments`.
- `BookingListeners`: consumes `booking.created` → creates a pending payment for the booking; `booking.cancelled` → cancels or refunds a paid payment.
- `PaymentService` checks the payment deadline, validates card fields, calls `CardSimulator` (Luhn check; numbers ending `0002` declined insufficient funds, `0069` expired), stores payment, writes `PaymentSucceeded` or `PaymentFailed` to the outbox in the same transaction. Cancellation after a finished payment writes `PaymentRefunded`.
- booking-service consumes `PaymentSucceeded` and confirms the booking (only if still `PENDING_PAYMENT`; a late payment for a cancelled booking is refunded via `BookingCancelled`).

### ticket-service

- `TicketController`: `GET /api/tickets?bookingId=`, `GET /api/tickets`, `GET /api/tickets/{code}`, `POST /api/tickets/{code}/check-in`. Check-in is `STAFF`/`ADMIN`, `VALID → USED`, 409 otherwise.
- `BookingListeners`: on `booking.confirmed` issues one ticket per seat with a random 12-character code (idempotent per booking via `BookingRecord` + inbox); on `booking.cancelled` voids `VALID` tickets.
- Tests cover concurrent/duplicate event delivery and check-in transitions.

---

## 9. Front end (Angular)

`frontend/` is an Angular 21 app with standalone components and signals:

| Area | Files |
|---|---|
| bootstrap / routes | `src/main.ts`, `src/app/app.ts`, `src/app/app.routes.ts`, `app.config.ts` |
| auth | `core/session.service.ts` (OIDC via `angular-auth-oidc-client`), `core/guards.ts` (`authGuard`, `roleGuard`) |
| API client/models | `core/api.service.ts`, `core/models.ts`, `core/event-lookup.service.ts` |
| helpers | `core/format.ts` (card grouping), `rolesOf` in `session.service.ts` (safe array check) |
| pages | `pages/events`, `event`, `bookings`, `booking`, `tickets`, `notifications`, `profile`, `admin-events`, `check-in`, `callback`, `not-found` |
| Keycloak / proxy | `src/environments/environment.ts`, `proxy.conf.json` (`/api/**` → gateway :8080) |

`ng serve` redirects `/api/**` to the gateway; the OIDC interceptor adds the access token to API calls. Roles in the UI only shape menus/routes; gateway and services enforce security. The check-in page keeps the failure reason visible after a failed check-in (`pages/check-in.page.ts` + `check-in.page.spec.ts`).

---

## 10. Startup order and one complete flow

`docker-compose.yml` health-gated startup:

```
mysql ─► mysql-init ─┬─► event-service ─► booking-service ─► api-gateway
                     │        ▲                  ▲
config-server ─► discovery-server ─► customer-service ─────┘
                     ├─► payment-service ────────┘ (needs kafka-init)
                     ├─► ticket-service (needs kafka-init)
                     └─► notification-service (needs kafka-init)
kafka ─► kafka-init (creates topics + .dlt, exits 0) ─► payment-service, ticket-service, notification-service
keycloak ─► api-gateway (JWKS)
```

Each service Dockerfile defines `HEALTHCHECK` on `/actuator/health` (or Kafka broker API versions). `customer-service`, `event-service` and `booking-service` do not wait for Kafka: `booking-service` can write to the outbox while Kafka is down, and `event-service` only consumes.

### Flow: browse, book, pay, get ticket, check in

```
1  Angular/browser → Keycloak :8180 (OIDC + PKCE) → access token
2  GET :8080/api/events → gateway (JWT) → Eureka → event-service → published events
3  POST :8080/api/bookings (Bearer token)
     gateway validates JWT, resolver maps user → customerId (creates customer on first use),
             sets X-User-Id / X-Customer-Id / X-User-Roles
     booking-service BookingController → Caller.requireCustomerId()
     BookingServiceImpl.create():
       Feign customer/get → event/get (circuit breaker + bounded retry)
       DB tx: booking RESERVING
       Feign reserveSeats (idempotent, keyed by bookingId)
       DB tx: PENDING_PAYMENT + outbox BookingCreated
     outbox relay → Kafka ticketflow.booking.created
4  payment-service BookingListeners → creates PENDING payment
5  POST :8080/api/payments/bookings/{id}/pay → PaymentService → CardSimulator
     DB tx: payment SUCCEEDED + outbox PaymentSucceeded
     outbox relay → Kafka ticketflow.payment.succeeded
6  booking-service PaymentSucceededListener → BookingTransitions.confirmPaid()
     DB tx: CONFIRMED + outbox BookingConfirmed
     outbox relay → Kafka ticketflow.booking.confirmed
7  ticket-service BookingListeners → issues one ticket per seat
   notification-service TicketflowListeners → stores notification
8  GET :8080/api/tickets → ticket codes
9  POST :8080/api/tickets/{code}/check-in (STAFF) → VALID → USED
```

If payment times out or the user cancels, `BookingExpiryJob`/`BookingController.cancel` writes `CANCELLED + BookingCancelled` in one transaction; event-service releases seats, payment-service refunds if needed, ticket-service voids tickets, notification-service stores the notification. All consumers de-duplicate on message `eventId` through the inbox or idempotent domain state.

In this flow:

- **Config Server** gave every service its settings at startup (ports, databases, timeouts, topic names, breaker rules).
- **Eureka** let the gateway and Feign find services by name.
- **Keycloak + gateway** established identity and roles; services enforced ownership with `Caller`.
- **Circuit breakers** turn dependency outages into fast `503`s; **outbox/inbox** make event delivery reliable and de-duplicated.
