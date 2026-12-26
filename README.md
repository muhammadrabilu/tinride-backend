# Tin Ride backend

Spring Boot 4 (Java 21) API for the Tin Ride apps, with PostgreSQL. Docker Compose runs both, the same way on your
computer and on a VM.

## Run it locally

Needs Docker (Docker Desktop on a Mac).

```sh
cp .env.example .env        # then set DB_PASSWORD and JWT_SECRET (openssl rand -hex 32)
docker compose up -d --build
docker compose logs -f tinride-api  # wait for "Started TinrideApplication"
```

The API is on http://localhost:8080 (`APP_PORT` in `.env`), the database on `localhost:5432` for a client such as
DBeaver or `psql` (user and password from `.env`).

Stop it with `docker compose down`. The database is kept in the `db-data` volume; `docker compose down -v` deletes
it and starts empty next time.

### From the IDE instead

Start only the database, then run `TinrideApplication` from IntelliJ, or with Maven:

```sh
docker compose up -d db
./mvnw spring-boot:run
```

The app reads `.env` from the project folder, so it needs no environment variables. If it can't log in to the
database, Hibernate reports "Unable to determine Dialect": check the database is running and `.env` has the password
it was created with.

## Profiles: dev and prod

| | dev | prod |
|---|---|---|
| Used when | running from IntelliJ or `./mvnw spring-boot:run` (the default) | `SPRING_PROFILES_ACTIVE=prod`; Docker Compose uses prod unless `.env` says `dev` |
| Login codes | none sent; **123456** logs anyone in | generated and sent to the phone |
| Logs | Tin Ride code at DEBUG | INFO; no stack traces in error replies |

Prod refuses to start if a fixed code is set (`ProdGuard`). To test on phones through Docker, put
`SPRING_PROFILES_ACTIVE=dev` in `.env`; never on the server.

## Logging in

Sign up and login are by a code sent to the phone number (`POST /auth/register`, `/auth/login`, `/auth/validate-otp`,
`/auth/refresh`, `/auth/logout`; the contract is `docs/api/auth.md` in the app repo). Every other endpoint needs the
access token from `/auth/validate-otp` as `Authorization: Bearer <token>`.

Tokens are stateless JWTs; the server keeps no sessions. The access token (15 minutes) is checked by its signature
and expiry alone. The refresh token (30 days from login, never extended) is checked at `/auth/refresh` against two
values on the user: `token_version` (bumped by logout, a login on another phone, suspension) and `active_device_id`
(one phone per account). The old `auth_sessions` and `device_tokens` tables are no longer used and can be dropped
(`DROP TABLE auth_sessions, device_tokens;`); push tokens are now in `push_tokens`.

**In dev** the code is always **123456** and nothing is sent.

**In prod** codes go by WhatsApp or SMS through Sendchamp; the server won't start without `SENDCHAMP_API_KEY`.

### Who sends login codes (`com.tinride.auth.otp`)

- Each company that delivers codes is an `OtpProvider`: its own class and settings, knowing nothing of the others.
  Today: `sendchamp` and `log` (writes the code to the log; dev, staging and tests only, refused in prod).
- `OtpRouter` is the one place that picks them, from `OTP_SMS` and `OTP_WHATSAPP` (comma-separated, tried in order,
  e.g. `sendchamp,termii`). When no WhatsApp provider delivers, the code goes by SMS and the app is told (`sentBy`).
- A provider sorts its failures for the router: retryable (try the next provider), rejected (the number was
  refused: don't try others of that channel), out of funds or misconfigured (also pushes "Login codes need
  attention" to admins' phones, at most hourly). If nothing delivers, the user sees "We couldn't send your code. Try
  again in a minute." and the try doesn't count against their limits.
- The routes are checked at start-up: a typo, a missing key or `log` in prod stops the server with the reason.
- The log shows the number masked (`234803****567`) and the provider's reference, never the code.

**Adding a provider** (e.g. Termii): a class implementing `OtpProvider` (`name()`, `channels()`, `missingSetting()`,
`send()` that throws `OtpDeliveryException` with a kind), its `@ConfigurationProperties` under
`tinride.otp.providers.<name>.*`, the settings in `application.properties`, `compose.yaml` and `.env.example`, and a
test against a local stand-in for its API (like `SendchampProviderTest`). Then list it in `OTP_SMS` / `OTP_WHATSAPP`.

**Sendchamp setup:** sign up, fund the wallet, copy the live key (Account Settings → API Key/Webhook) into
`SENDCHAMP_API_KEY`. Codes go through its verification API with our own code, from the account's default sender
until ours are approved: register the "TinRide" SMS sender ID (Transactional, takes 2+ weeks with the telcos) and a
WhatsApp Business number, then set `SENDCHAMP_SMS_SENDER` / `SENDCHAMP_WHATSAPP_SENDER`. No code change.

**Deleting an account** (`AccountDeletionService`; the stores require it): in the app (Settings → Delete my account) or
on the web page `/delete-account` (put its link in the Play Console's data-safety form). It's at once and confirmed by
a code. Only the basic personal data is erased: name, email, photo (file too), state and area, and the phone number,
replaced by `deleted-<id>` so the number can sign up again as a new account. The row stays with `deleted_at` set, so
rides, the driver or park profile and commission receipts are kept (shown as "Deleted user"). Refused during a ride,
while a driver owes commission or has a payment waiting, and for admins.

**Admin account:** admins can't sign up in the apps. Put a number in `ADMIN_PHONE` in `.env`; it becomes an admin
account the next time the app starts, and logs in to the admin app with a code like everyone else.

**Profile photos** are kept in the `photos` Docker volume (in `data/photos` when run from IntelliJ) and served at
`/media/profile/...`. The links point at `PUBLIC_BASE_URL`: set it to `http://<this computer's IP>:8080` to test on
phones, and to the public address (e.g. `https://api.tinride.com`) on the server.

## Rides and drivers

- **Google Maps** gives place search, road distances and routes: set `GOOGLE_MAPS_API_KEY` (Places API (New), Routes
  API, Geocoding API; restrict the key to the server's IP). Without it the server starts, and place search and fares
  answer "Place search isn't available right now…". Keys for the phone apps are separate (`docs/maps.md` in the app repo).
- **Rides run 24/7.** A booked ride is offered to the nearest free driver of its vehicle type for 20 s, then the next;
  with nobody in 3 minutes it's cancelled with a message. Contracts: `docs/api/rides.md` and `driver.md` in the app repo.
- **Drivers are checked in person** at the office, then approved in the desktop admin app (Drivers): that records the
  vehicle and gives a Tin Ride ID (TR-JOS-00001). Until then they can't go online.
- **Ratings** (`com.tinride.rating`): after a completed trip each side rates the other once, within 24 hours, and can't
  change it. Each person's average (last 100) and count are kept on `users`; they show once someone has 3. Admin sees
  a driver's last 20 and a "Low rating" badge (under 4.0 over 10 or more). Nothing happens automatically on a low one.

**Push notifications** (ride requests for drivers, trip updates for passengers) go through Firebase: set
`FIREBASE_CREDENTIALS` to the service-account key as base64 (`base64 -i key.json | tr -d '\n'`; a path to the JSON
file, or the JSON itself, also work).
Without it nothing is pushed and drivers only get requests while their app is open. Setup: `docs/notifications.md` in
the app repo.

API docs while it runs: http://localhost:8080/doc

## Deploy on a VM

On a Linux VM with Docker and the Compose plugin installed
([Docker's install guide](https://docs.docker.com/engine/install/)):

```sh
git clone git@github.com:muhammadrabilu/tinride-backend.git
cd tinride-backend
cp .env.example .env
nano .env                   # DB_PASSWORD and JWT_SECRET: long random values, e.g. from: openssl rand -hex 32
docker compose up -d --build
```

Both containers restart on their own after a crash or a reboot, as long as Docker itself starts at boot (Docker's
installer sets this up; check with `systemctl is-enabled docker`, or turn it on with `sudo systemctl enable docker`).
Only `docker compose down` or `stop` keeps them stopped.

Without `.env`, or with `DB_PASSWORD` or `JWT_SECRET` empty, nothing starts: Compose says which setting is missing.

**Update** to the latest code:

```sh
git pull
docker compose up -d --build
```

**Firewall:** open only the API port (8080, or put a reverse proxy such as Caddy or Nginx in front for HTTPS on 443).
The database listens on 127.0.0.1 only, so it can't be reached from outside the VM.

### Behind an nginx in Docker (staging.tinride.com)

On the staging VM, Konfast's nginx (`konfast-nginx`) holds 80 and 443. Tin Ride stays its own Compose project; it
joins Konfast's `konfast` network, and nginx serves `staging.tinride.com` from Tin Ride's own site file. Konfast's
staging compose mounts `/srv/nginx-sites` into nginx and its template includes `*.conf` from there, so deploys keep it.

1. In this folder's `.env`:
   ```sh
   COMPOSE_FILE=compose.yaml:compose.proxy.yaml
   PROXY_NETWORK=konfast
   SPRING_PROFILES_ACTIVE=dev        # staging: 123456 logs in, no codes sent
   PUBLIC_BASE_URL=https://staging.tinride.com
   ```
   Then `docker compose up -d --build`. The API isn't on port 8080 of the VM any more. Check that nginx reaches it:
   `docker exec konfast-nginx wget -qO- http://tinride-api:8080/delete-account | head -3`.
2. Get the certificate first (nginx won't start with a site whose certificate is missing, and Konfast would stop with
   it). Konfast's port-80 block doesn't answer for this name, so put only this file's first `server { … }` (port 80) in
   `/srv/nginx-sites/staging.tinride.com.conf`, reload (`docker exec konfast-nginx nginx -t && docker exec
   konfast-nginx nginx -s reload`), then:
   ```sh
   docker exec konfast-certbot certbot certonly --webroot -w /var/www/certbot -d staging.tinride.com \
     --email you@example.com --agree-tos --no-eff-email
   ```
3. Copy the whole `deploy/nginx/staging.tinride.com.conf` there, `nginx -t`, reload. Check from anywhere:
   `curl https://staging.tinride.com/delete-account`.

Konfast's certbot (`certbot renew`, every 12 h) renews this certificate with its own, and nginx reloads every 6 h.
If Tin Ride is stopped, nginx still starts and Konfast keeps working; staging.tinride.com answers 502 until it's back.

**Back up the database:**

```sh
docker compose exec db pg_dump -U tinride tinride > backup-$(date +%F).sql
docker compose run --rm -v "$PWD":/backup --entrypoint tar app czf /backup/photos-$(date +%F).tgz -C /app/data photos
```

## Settings (`.env`)

| Name | What it is | Default |
|------|------------|---------|
| `DB_NAME`, `DB_USER` | Database and user, created on first start | `tinride` |
| `DB_PASSWORD` | Database password (required) | — |
| `DB_PORT` | Database port for clients on this machine | `5432` |
| `APP_PORT` | Port the API listens on | `8080` |
| `JPA_DDL_AUTO` | `update` creates and alters tables from the entities; use `validate` once migrations are in place | `update` |
| `SPRING_PROFILES_ACTIVE` | `prod` (real codes) or `dev` (123456, nothing sent) | dev when run from the IDE; prod in Docker |
| `JWT_SECRET` | Signs login tokens (required, 32+ characters). Changing it logs everyone out | — |
| `ADMIN_PHONE` | Becomes an admin account at start-up | none |
| `PUBLIC_BASE_URL` | How phones reach this server, for photo links | `http://localhost:8080` |
| `FIREBASE_CREDENTIALS` | Firebase service-account key for push notifications: base64 (or JSON, or a file path) | none (no pushes) |
| `TIN_BANK_NAME`, `TIN_BANK_ACCOUNT_NUMBER`, `TIN_BANK_ACCOUNT_NAME` | Where drivers pay commission: shown in the app and on bank-transfer receipts | empty |
| `FILES_DIR` | Drivers' uploaded payment proofs (a Docker volume, `files`, in compose) | `data/files` |
| `OTP_SMS`, `OTP_WHATSAPP` | Who sends login codes, in order (`sendchamp`, `log`) | `sendchamp` in prod, `log` otherwise |
| `SENDCHAMP_API_KEY` | Sendchamp live key (required in prod) | none |
| `SENDCHAMP_SMS_SENDER`, `SENDCHAMP_WHATSAPP_SENDER` | Our approved SMS sender ID and WhatsApp number | the account's default |
| `GOOGLE_MAPS_API_KEY` | Google Maps Platform key for place search and routes | none (search and fares off) |
| `ACCESS_TOKEN_TTL`, `REFRESH_TOKEN_TTL` | How long a token works before a refresh, and how long a login lasts | `15m`, `30d` |

Changing `DB_PASSWORD` after the first start doesn't change the existing database's password: change it in
PostgreSQL too, or start a new volume.

## Commission

Drivers owe 13% of each completed fare. What they owe is the commission of their completed rides minus the payments
Tin HQ approved; at the limit (₦5,000, in Fares) the system flags them by itself: no going online and no new rides
(a trip in progress is finished first). They pay by bank transfer and upload the receipt, or in cash at the office;
Tin HQ approves each payment in the admin app, which issues a numbered PDF receipt (`payment_receipts`, never changed;
mistakes are reversed with a receipt of their own). Receipts and proofs open through signed links (`/files/…`) that
last a day. Code: `com.tinride.commission`.
