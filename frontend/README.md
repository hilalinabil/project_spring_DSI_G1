# TicketFlow web front end

Angular 21 (standalone components, signals). Sign-in with Keycloak (OpenID Connect,
authorization code flow + PKCE, client `ticketflow-web`), all data through the API gateway.

## Run it

The backend must be running (`docker compose up -d` at the repository root): gateway on
`localhost:8080`, Keycloak on `localhost:8180`.

```bash
cd frontend
npm install
npm start            # http://localhost:4200
```

Requires Node `^20.19`, `^22.12` or `>=24`. With npm 9.2, `npm install` can fail with
`Cannot read properties of null (reading 'edgesOut')` (npm bug): use `npx npm@10 install`.

`ng serve` proxies `/api/**` to the gateway (`proxy.conf.json`), so the browser calls the
API on its own origin. Keycloak accepts `http://localhost:4200/*` as a redirect URI
(`docker/keycloak/ticketflow-realm.json`).

Demo accounts: `alice` / `alice123` (customer), `staff` / `staff123` (check-in),
`admin` / `admin123` (manage events). Test card: `4242 4242 4242 4242`, any future
expiry, any CVC; numbers ending in `0002` are declined.

## Pages

| Path | Who | What |
|---|---|---|
| `/` | everyone | Published events |
| `/events/:id` | everyone (booking: signed in) | Event details, book seats |
| `/bookings` | customer | My bookings |
| `/bookings/:id` | owner | Status, payment deadline, card payment, tickets, cancellation |
| `/tickets` | customer | My tickets (codes to show at the entrance) |
| `/notifications` | customer | Booking and payment notifications |
| `/profile` | customer | Contact details (`/api/customers/me`) |
| `/admin/events` | ADMIN | Create drafts, publish, close sales |
| `/staff/check-in` | STAFF, ADMIN | Look up a ticket code and admit |

Roles only shape the UI (menus, route guards). The gateway and the services enforce them.

## Layout

```
src/app/
  core/       API client and models, Keycloak session, guards, formatting helpers
  pages/      one standalone component per route (lazy-loaded)
  app.*       shell: top bar, navigation, footer
src/environments/environment.ts   API prefix, Keycloak issuer and client, currency
```

## Build

```bash
npm run build        # dist/frontend
```
