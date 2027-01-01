# TicketFlow config snapshot

This directory is a **read-only reference snapshot** of the separate
`ticketFlow-config` repository (branch `main`, commit `f681bd2`). The running
Config Server still serves the files from the GitHub repository configured by
`CONFIG_GIT_URI` in `.env`; it does not read this folder.

Why it exists:

- reviewers can see the actual ports, datasource settings, Feign timeouts,
  circuit-breaker rules, Kafka topics and gateway routes without network access;
- when something changes in `ticketFlow-config`, copy the updated YAML files back
  here so this snapshot stays in sync.

Files:

| File | Used by |
|---|---|
| `application.yaml` | every config client: Eureka, Kafka bootstrap/serializers, topic names |
| `api-gateway.yaml` | gateway port, routes, Swagger UI, CORS |
| `customer-service.yaml` / `customer-service-dev.yaml` | customer-service (`dev` profile example) |
| `event-service.yaml` | event-service |
| `booking-service.yaml` | booking-service: Feign, Resilience4j, booking timers |
| `payment-service.yaml` | payment-service |
| `ticket-service.yaml` | ticket-service |
| `notification-service.yaml` | notification-service |

No secrets are present here: passwords and tokens are referenced as environment
variables (`${DB_PASSWORD}`, `${CONFIG_GIT_TOKEN}`, ...).
