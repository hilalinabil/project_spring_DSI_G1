# TicketFlow — Testing & Usage Guide

This guide explains how to start TicketFlow, open the web application, use every role, and test both the UI and the API.

> **Important:** the Angular front end is **not** a Docker container. `docker-compose.yml` runs only the backend (services, MySQL, Kafka, Keycloak, Config Server, Eureka). The front end runs locally with `npm start` on **http://localhost:4200** and proxies `/api/**` to the gateway on `localhost:8080`.

---

## 1. What runs where

| Component | URL / Port | How it runs |
|---|---|---|
| Angular front end | <http://localhost:4200> | `npm start` inside `frontend/` |
| API Gateway | <http://localhost:8080> | Docker `api-gateway` |
| Swagger UI | <http://localhost:8080/swagger-ui.html> | served through the gateway |
| Keycloak | <http://localhost:8180> | Docker `keycloak` (admin console at `/admin`) |
| Eureka dashboard | <http://localhost:8761> | Docker `discovery-server` |
| Config Server | internal `:8888` | Docker `config-server` |
| MySQL | `127.0.0.1:3306` | Docker `mysql` |
| Kafka | `127.0.0.1:9094` (host), `kafka:9092` (internal) | Docker `kafka` |
| Business services | internal 8081–8086 | Docker: customer, event, booking, notification, payment, ticket |

If port **4200** is not listening, the front end simply has not been started yet. Start it with the commands in section 4.

---

## 2. Prerequisites

- Docker Engine + Docker Compose (BuildKit enabled — default in modern Docker)
- JDK 21 (only for running backend tests/builds outside Docker)
- Node.js `^20.19`, `^22.12` or `>=24` (for Angular 21)
- `curl` and `jq` (for the API test commands)
- A `.env` file at the repository root

```bash
cp .env.example .env
```

The default `.env.example` values are fake demo values and are sufficient for local testing. Never commit `.env`.

---

## 3. Start the backend (Docker)

From the repository root:

```bash
docker compose up -d --build
```

The service Dockerfiles use a shared BuildKit Maven cache (`/root/.m2`), so the first build downloads dependencies once and later rebuilds are fast.

Wait until everything is healthy:

```bash
docker compose ps
```

Expected:

- `ticketflow-api-gateway` — healthy, port `8080`
- `ticketflow-keycloak` — healthy, port `8180`
- `ticketflow-mysql`, `ticketflow-kafka`, `ticketflow-config-server`, `ticketflow-discovery-server`, and the 6 business services — healthy/up
- `ticketflow-mysql-init` and `ticketflow-kafka-init` — `Exited (0)`

Quick backend checks:

```bash
curl -fsS http://localhost:8080/actuator/health | jq .
curl -s -H 'Accept: application/json' http://localhost:8761/eureka/apps | jq -r '.applications.application[].name'
docker exec ticketflow-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:9092 --list
```

### Running a clean isolated stack (optional)

If an old MySQL volume has a password that no longer matches `.env`, you can keep the old volumes untouched and run a fresh test stack under another Compose project name:

```bash
COMPOSE_PROJECT_NAME=ticketflow-test docker compose up -d --build
COMPOSE_PROJECT_NAME=ticketflow-test docker compose ps
```

All commands in this guide still work because container names and published ports are the same.

> **Never run two Compose projects at the same time** — they use the same containers/ports (`8080`, `8180`, `3306`, etc.); stop one before starting the other.

### If `mysql-init` fails with `Access denied`

An existing `ticketflow_mysql-data` volume was created with a different root password. Options:

- Align `MYSQL_ROOT_PASSWORD` in `.env` with the old volume, or
- Recreate a clean environment (**deletes local data**):

```bash
docker compose down -v
docker compose up -d --build
```

Or test non-destructively with `COMPOSE_PROJECT_NAME=ticketflow-test` as shown above.

---

## 4. Start the front end (port 4200)

Open a second terminal:

```bash
cd frontend
npm install
npm start
```

Then open:

**<http://localhost:4200>**

Important:

- Use `http://localhost:4200`, **not** `http://127.0.0.1:4200` — Keycloak is configured for `http://localhost:4200/*`.
- Keep the `npm start` terminal running while testing.
- `ng serve` proxies `/api/**` to `http://localhost:8080` (`frontend/proxy.conf.json`).
- Keycloak issuer is `http://localhost:8180/realms/ticketflow`, client `ticketflow-web` (authorization code flow + PKCE).

If `npm install` fails with `Cannot read properties of null (reading 'edgesOut')` on npm 9.2, run:

```bash
npx npm@10 install
```

Verify the front end is reachable and proxying:

```bash
curl -I http://localhost:4200/
curl -sS 'http://localhost:4200/api/events?page=0&size=5' | jq .
```

Production bundle check:

```bash
cd frontend
npm run build   # output in frontend/dist/frontend
```

The Angular app is intentionally served by `ng serve` in development; it is not part of `docker-compose.yml`.

---

## 5. Demo accounts and test cards

Keycloak realm `ticketflow` demo users:

| Username | Password | Roles | Can do |
|---|---|---|---|
| `alice` | `alice123` | `CUSTOMER` | Browse, book, pay, view own bookings/tickets/notifications, edit profile |
| `bob` | `bob123` | `CUSTOMER` | Same as alice, cannot access alice's data |
| `staff` | `staff123` | `CUSTOMER`, `STAFF` | Check in tickets at `/staff/check-in` |
| `admin` | `admin123` | `CUSTOMER`, `ADMIN` | Manage events, admin access to all APIs |

Self-registration is enabled on the login page; every new user gets the `CUSTOMER` role.

Payment simulator (`CardSimulator`):

| Case | Card behaviour |
|---|---|
| Success | Any Luhn-valid number, e.g. `4242 4242 4242 4242` |
| Insufficient funds | Numbers ending in `0002` → `402` declined |
| Expired card | Numbers ending in `0069` → `402` declined |

Use any future expiry such as `12/30` and any CVC such as `123`.

---

## 6. Using the web application

### 6.1 Customer flow (alice)

1. Open <http://localhost:4200> — the public catalogue lists published events.
2. Click an event to open `/events/:id`.
3. Click **Sign in** / **Book**; on the Keycloak login page use `alice` / `alice123`.
4. Choose quantity (1–10) and book.
5. Open **My bookings** (`/bookings`) → open the booking (`/bookings/:id`).
   - Status starts as `PENDING_PAYMENT` with a payment deadline (15 minutes).
6. Pay with the test card:
   - Card holder: any name
   - Card number: `4242 4242 4242 4242`
   - Expiry: future date, e.g. `12/30`
   - CVC: any 3 digits
7. After payment, the booking becomes `CONFIRMED`, tickets appear on the booking page, and the ticket codes appear under **My tickets** (`/tickets`).
8. Check **Notifications** (`/notifications`) for `BOOKING_CREATED` and `BOOKING_CONFIRMED`.
9. Check **Profile** (`/profile`) for the account created automatically from the Keycloak user (`/api/customers/me`).
10. Cancelling an unpaid/paid booking is available on the booking page. Cancellation releases seats; a paid booking is refunded by the payment service.

### 6.2 Admin flow (admin)

1. Sign in as `admin` / `admin123`.
2. Open **Manage events** (`/admin/events`).
3. Create an event while `DRAFT` (title, description, venue, city, future start date/time, price, capacity).
4. **Publish** it → it becomes visible in the public catalogue.
5. **Close** it when sales should stop.
6. Admin can also list drafts/closed events, view any booking, and access gateway routes via Swagger/API.

### 6.3 Staff check-in flow (staff)

1. Note a ticket code from alice's **My tickets** page (12 alphanumeric characters).
2. Sign in as `staff` / `staff123`.
3. Open **Check-in** (`/staff/check-in`).
4. Enter the ticket code and submit.
5. First check-in marks the ticket `USED`. Submitting the same code again shows the `409` reason (`already checked in`) while keeping the error visible and refreshing the ticket state.
6. A `CUSTOMER` account trying to check in gets `403`.

### 6.4 Route access

| Path | Who |
|---|---|
| `/` | everyone (published events) |
| `/events/:id` | everyone (booking requires sign-in) |
| `/bookings`, `/bookings/:id`, `/tickets`, `/notifications`, `/profile` | signed-in customer |
| `/admin/events` | `ADMIN` |
| `/staff/check-in` | `STAFF` or `ADMIN` |

The UI guards only shape navigation. The gateway and services enforce the same rules server-side.

---

## 7. Automated tests

### Backend

```bash
./mvnw -B -ntp verify
```

- 149 JUnit tests across the modules.
- No Docker/MySQL/Kafka needed: uses H2 and an embedded Kafka broker in tests.
- Covers services, controllers, repositories/concurrency, booking saga, circuit breakers, outbox/inbox/DLT, gateway security, and customer 409 retry.

Single module example:

```bash
./mvnw -B -ntp -pl services/api-gateway -am test
```

### Front end

```bash
cd frontend
npm test -- --watch=false
npm run build
```

Current frontend tests: formatting helpers, role parsing, and the check-in page error flow.

### Compose validation

```bash
cp .env.example .env   # only if .env does not exist
docker compose config --quiet
```

CI (`.github/workflows/ci.yml`) runs backend verify, frontend install/build/test, and Compose validation.

---

## 8. Manual API testing with curl

Make sure the backend is running. Export tokens first:

```bash
GW=http://localhost:8080
KC=http://localhost:8180/realms/ticketflow/protocol/openid-connect/token

get_token() {
  curl -fsS -X POST "$KC" \
    -d grant_type=password -d client_id=ticketflow-web \
    -d "username=$1" -d "password=$2" | jq -r .access_token
}

ALICE=$(get_token alice alice123)
STAFF=$(get_token staff staff123)
ADMIN=$(get_token admin admin123)
```

### 8.1 Public access and auth rules

```bash
# Gateway health — public
curl -fsS "$GW/actuator/health" | jq .

# Public published events
curl -fsS "$GW/api/events?page=0&size=10" | jq .

# No token on a protected endpoint → 401
curl -s -o /dev/null -w '%{http_code}\n' "$GW/api/customers/me"

# Alice's profile (created on first call) → 200
curl -fsS -H "Authorization: Bearer $ALICE" "$GW/api/customers/me" | jq .

# Customer trying to create an event → 403
curl -s -o /dev/null -w '%{http_code}\n' -X POST "$GW/api/events" \
  -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' \
  -d '{"title":"No","description":"x","venue":"v","city":"c","startDateTime":"2027-12-20T20:00:00","price":10.00,"capacity":10}'
```

### 8.2 Admin: create and publish an event

```bash
EVENT_ID=$(curl -fsS -X POST "$GW/api/events" \
  -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' \
  -d '{"title":"API Jazz Night","description":"Live jazz","venue":"Theatre Mohammed V","city":"Rabat","startDateTime":"2027-12-20T20:00:00","price":150.00,"capacity":10}' \
  | jq -r .id)

# Draft is hidden publicly → 404
curl -s -o /dev/null -w '%{http_code}\n' "$GW/api/events/$EVENT_ID"

# Publish
curl -fsS -X PATCH "$GW/api/events/$EVENT_ID/publish" \
  -H "Authorization: Bearer $ADMIN" | jq '{id,status,availableSeats}'
```

### 8.3 Customer: book, pay, receive tickets

```bash
# Book 2 seats (identity comes from the JWT)
BOOKING_ID=$(curl -fsS -X POST "$GW/api/bookings" \
  -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' \
  -d "{\"eventId\":$EVENT_ID,\"quantity\":2}" | jq -r .id)

# Payment record is created asynchronously by Kafka; wait a moment if needed
curl -fsS -H "Authorization: Bearer $ALICE" \
  "$GW/api/payments/bookings/$BOOKING_ID" | jq '{bookingId,status,amount}'

# Pay with the test card
curl -fsS -X POST "$GW/api/payments/bookings/$BOOKING_ID/pay" \
  -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' \
  -d '{"cardHolder":"Alice Martin","cardNumber":"4242424242424242","expiry":"12/30","cvc":"123"}' \
  | jq '{bookingId,status}'

# Wait until the booking is confirmed and tickets are issued
sleep 2
curl -fsS -H "Authorization: Bearer $ALICE" "$GW/api/bookings/$BOOKING_ID" | jq '{id,status}'
TICKETS=$(curl -fsS -H "Authorization: Bearer $ALICE" "$GW/api/tickets?bookingId=$BOOKING_ID")
echo "$TICKETS" | jq '[.[] | {code,status}]'
T1=$(echo "$TICKETS" | jq -r '.[0].code')
```

### 8.4 Notifications, check-in, cancellation, ownership

```bash
# Notifications stored from Kafka events
curl -fsS -H "Authorization: Bearer $ALICE" "$GW/api/notifications" | jq '[.content[].type]'

# Staff checks in the first ticket → 200 USED
curl -fsS -X POST "$GW/api/tickets/$T1/check-in" \
  -H "Authorization: Bearer $STAFF" | jq '{code,status}'

# Duplicate check-in → 409
curl -s -X POST "$GW/api/tickets/$T1/check-in" \
  -H "Authorization: Bearer $STAFF" | jq .

# Customer cannot check in → 403
curl -s -o /dev/null -w '%{http_code}\n' -X POST "$GW/api/tickets/$T1/check-in" \
  -H "Authorization: Bearer $ALICE"

# Book another seat, cancel it, and verify seats are returned
B2=$(curl -fsS -X POST "$GW/api/bookings" \
  -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' \
  -d "{\"eventId\":$EVENT_ID,\"quantity\":1}" | jq -r .id)
curl -fsS -X POST "$GW/api/bookings/$B2/cancel" \
  -H "Authorization: Bearer $ALICE" | jq '{id,status,cancellationReason}'

# Non-owner cannot read alice's booking (staff is a different customer) → 403
curl -s -o /dev/null -w '%{http_code}\n' \
  -H "Authorization: Bearer $STAFF" "$GW/api/bookings/$BOOKING_ID"
```

---

## 9. Verify Kafka, outbox, inbox and databases

### Kafka topics and consumer groups

```bash
docker exec ticketflow-kafka /opt/kafka/bin/kafka-topics.sh \
  --bootstrap-server kafka:9092 --list | sort

docker exec ticketflow-kafka /opt/kafka/bin/kafka-consumer-groups.sh \
  --bootstrap-server kafka:9092 --list
```

Topics should include the 6 main topics and a `.dlt` for each:

- `ticketflow.booking.created` / `.confirmed` / `.cancelled`
- `ticketflow.payment.succeeded` / `.failed` / `.refunded`
- each with `<topic>.dlt`

Poison messages land in `.dlt`; in a healthy flow the `.dlt` topics stay empty.

### Database / outbox / inbox checks

```bash
set -a; source .env; set +a
q() { docker exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" ticketflow-mysql mysql -uroot -N -e "$1"; }

q "SELECT CONCAT('booking outbox total=', COUNT(*), ' unpublished=', SUM(published_at IS NULL)) FROM booking_db.outbox_events;"
q "SELECT CONCAT('payment outbox total=', COUNT(*), ' unpublished=', SUM(published_at IS NULL)) FROM payment_db.outbox_events;"
q "SELECT CONCAT('notifications=', COUNT(*)) FROM notification_db.notifications;"
q "SELECT CONCAT('notification inbox=', COUNT(*)) FROM notification_db.processed_messages;"
q "SHOW DATABASES LIKE '%_db';"
```

Expected after a successful flow: all outbox rows are published (`unpublished=0`), notifications and processed messages are recorded, and all 6 databases exist.

### Service health and circuit breakers

```bash
docker compose ps
docker exec ticketflow-booking-service curl -fsS localhost:8083/actuator/circuitbreakers | jq .
docker exec ticketflow-booking-service curl -fsS localhost:8083/actuator/health | jq '.components.circuitBreakers'
```

---

## 10. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| No frontend container in `docker compose ps` | Expected: front end is not containerized. Run `cd frontend && npm start`. |
| `localhost:4200` connection refused | Front end not started; run `npm start` in `frontend/`. Check for port conflict with `ss -ltnp \| grep 4200`. |
| `/api` from the front end returns 502/504 | Backend gateway not running/healthy; run `docker compose ps` and check `docker compose logs api-gateway`. |
| Login redirects to an invalid redirect URI error | Use `http://localhost:4200` (not `127.0.0.1` or another host). Keycloak allows `http://localhost:4200/*`. |
| `401` on API calls | Token missing/expired; sign in again or fetch a new token with `get_token` from section 8. |
| `403` on an admin/check-in action | Logged-in user lacks `ADMIN` (manage events) or `STAFF`/`ADMIN` (check-in). Use the matching demo account. |
| `mysql-init` exits `1` with `Access denied` | Existing MySQL volume password differs from `.env`. See section 3 (`COMPOSE_PROJECT_NAME=ticketflow-test` for non-destructive test, or `docker compose down -v` to reset, which deletes data). |
| `docker compose up --build` seems slow | First build compiles 9 Maven services in Docker. The Dockerfiles now use a shared BuildKit Maven cache; first build should be ~2–3 minutes, rebuilds much faster. Make sure BuildKit is enabled (default modern Docker). |
| Docker build fails on `RUN --mount` | Docker/BuildKit is too old. Update Docker Desktop/Engine or enable BuildKit. |
| Services keep restarting after startup | Check `docker compose logs <service>`; usually Config Server could not fetch `ticketFlow-config` (`CONFIG_GIT_URI` in `.env`) or MySQL wasn't ready. |
| Ticket check-in page shows `409` | Ticket already used or voided; this is expected. The page keeps the error visible and refreshes the ticket state. |
| Stale test data | Reset a temporary stack with `COMPOSE_PROJECT_NAME=ticketflow-test docker compose down -v`, then start it again. |

Useful log commands:

```bash
docker compose logs -f api-gateway booking-service payment-service ticket-service notification-service
docker logs -f ticketflow-booking-service
docker logs -f ticketflow-config-server
```

---

## 11. Stop and clean up

```bash
# Front end: Ctrl+C in the terminal running npm start

# Backend (default project)
docker compose down          # keep data volumes
docker compose down -v       # also delete MySQL/Kafka/Keycloak data

# If you used the isolated test project
COMPOSE_PROJECT_NAME=ticketflow-test docker compose down
COMPOSE_PROJECT_NAME=ticketflow-test docker compose down -v
```

---

## 12. Quick checklist

- [ ] Backend healthy: `docker compose ps` shows gateway, Keycloak, MySQL, Kafka and all services healthy.
- [ ] Front end running on <http://localhost:4200> via `npm start`.
- [ ] Open the catalogue at <http://localhost:4200> (events load via `/api` proxy).
- [ ] Sign in as `alice` and book → pay `4242 4242 4242 4242` → booking `CONFIRMED` → tickets issued.
- [ ] Sign in as `admin` → `/admin/events` → create/publish an event.
- [ ] Sign in as `staff` → `/staff/check-in` → check in a ticket → `USED`; repeat → `409`.
- [ ] Notifications visible for the customer.
- [ ] Automated tests pass: `./mvnw verify`, `cd frontend && npm test -- --watch=false && npm run build`.
