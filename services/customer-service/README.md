# customer-service

> Customer profiles: the first business microservice of TicketFlow.

## Concept illustrated
A standalone Spring Boot REST service with its own database. It owns customer
data (name, email, phone). Authentication will be delegated to Keycloak later;
this service only manages the business profile.

## Overview
- **Port:** 8081 (from `customer-service.yaml` in the config repo)
- **Database:** MySQL `customer_db` (datasource and `ddl-auto: update` come from
  `customer-service.yaml` in the config repo, so data survives restarts). The packaged
  `application.yml` still says `create-drop`, but the config repo overrides it. Tests use H2.
- **Depends on:** `config-server` (must be up first: no `optional:` import) and `discovery-server`
- **Config demo:** `GET /api/config/message` returns `ticketflow.message`; `POST /actuator/refresh` reloads it without restart
  (internal: not routed by the gateway)

| Method | Path | Description |
|---|---|---|
| POST | `/api/customers` | Create a customer (201 + Location) |
| GET | `/api/customers/{id}` | Get one customer |
| GET | `/api/customers?page=0&size=20` | List customers, paginated (size 1 to 50, ordered by id) |
| PUT | `/api/customers/{id}` | Update a customer |
| DELETE | `/api/customers/{id}` | Delete a customer |

Errors use the common TicketFlow format `{status, error, message, path, timestamp}`
(same as event-service and booking-service): 400 validation, 404 not found,
409 duplicate email (including two concurrent requests with the same email,
caught by the database's unique constraint).

## Package layout
    controllers/   REST endpoints
    service/       business logic
    repos/         Spring Data repositories
    entities/      JPA entities
    dto/           request/response records (the API contract)
    exceptions/    domain exceptions and their HTTP mapping

## Run locally
    ./mvnw -pl services/customer-service spring-boot:run

    curl -i -X POST localhost:8081/api/customers \
      -H 'Content-Type: application/json' \
      -d '{"firstName":"Sara","lastName":"Idrissi","email":"sara@example.com"}'

## Run with Docker
    docker compose up -d --build customer-service    # from the repo root

## Run the tests
    ./mvnw -pl services/customer-service test

## Exercise
1. Add a `GET /api/customers?email=...` search endpoint with a test.

## Common pitfalls
- Exposing JPA entities directly in the API couples your contract to your
  database schema: that is why we use `CustomerResponse`.
- `open-in-view` is disabled on purpose to avoid lazy-loading surprises.
- Each service owns its data: `customer_db` is never read by another service.
