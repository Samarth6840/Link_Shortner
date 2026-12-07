# LinkPulse

LinkPulse is a small URL shortener with click analytics built with Spring Boot. It creates short codes for long URLs, redirects users quickly using Redis caching, and records click events asynchronously through RabbitMQ into MySQL.

## Stack
- Java 17
- Spring Boot 3.x (Maven)
- Spring Web, Spring Data JPA, Spring Data Redis, Spring AMQP, Validation
- MySQL, Redis, RabbitMQ (local, default ports)

## What each component does

### Spring Boot
Spring Boot is the application framework and runtime. It starts the embedded web server (Tomcat), wires components together (controllers, services, repositories), and auto-configures connections to MySQL, Redis, and RabbitMQ based on `application.yml` and the dependencies on the classpath.

### MySQL (source of truth)
MySQL stores durable data:
- `short_urls`: maps a `short_code` to the `original_url` (with `created_at`). `short_code` is unique and indexed.
- `click_events`: stores each click (`short_code`, `clicked_at`, `user_agent`, `referrer`) for analytics. `short_code` is indexed.

### Redis (cache)
Redis caches the mapping `url:{shortCode} -> originalUrl` with a 1-hour TTL. On redirect, the app checks Redis first to avoid a MySQL read on every click. Redis is a speed layer; MySQL remains the source of truth.

### RabbitMQ (async event pipeline)
RabbitMQ decouples "redirect the user" from "record the click". When a short link is hit, the app publishes a `ClickMessage` to a durable queue. A consumer reads messages and writes `click_events` to MySQL. This keeps redirects fast and makes click recording resilient. If publishing fails, the redirect still happens (the error is logged).

## Request flow (text diagram)

### Create short URL (`POST /api/urls`)
```
Client
  |  POST /api/urls { "url": "https://..." }
  v
UrlController  -> validates request (@Valid)
  |
  v
UrlService     -> validates http/https, generates 7-char base62 code,
  |               saves to MySQL (retries on unique collision, max 5)
  v
MySQL (short_urls)
  |
  v
Response: { shortCode, shortUrl, originalUrl }
```

### Redirect (`GET /{shortCode}`)
```
Browser
  |  GET /{shortCode}
  v
RedirectController
  |
  v
UrlService.resolveOriginalUrl()
  |-- Redis GET url:{shortCode}
  |      |-- HIT  -> log "CACHE HIT ..."  -> return URL
  |      \-- MISS -> log "CACHE MISS ..." -> MySQL SELECT short_urls
  |                                          -> Redis SET url:{shortCode} (TTL 1h)
  |                                          -> return URL
  |
  |-- publish ClickMessage to RabbitMQ (click.exchange -> click.queue)
  |      (on failure: log error, DO NOT break redirect)
  v
HTTP 302 Location: <originalUrl>
  |
  v
RabbitMQ (click.queue, durable)
  |
  v
ClickConsumer (@RabbitListener) -> saves ClickEvent to MySQL (click_events)
```

### Analytics (`GET /api/urls/{shortCode}/analytics`)
```
Client -> AnalyticsController -> UrlService
  -> verify short code exists (MySQL short_urls) else 404
  -> count + latest 10 clicks (MySQL click_events)
  -> { shortCode, totalClicks, recentClicks[] }
```

## Project structure
```
src/main/java/com/linkpulse/
  controller/   UrlController, RedirectController, AnalyticsController
  service/      UrlService
  entity/       ShortUrl, ClickEvent
  repository/   ShortUrlRepository, ClickEventRepository
  messaging/    RabbitConfig, ClickPublisher, ClickConsumer
  dto/          CreateUrlRequest, CreateUrlResponse, ClickMessage, AnalyticsResponse
  exception/    NotFoundException, GlobalExceptionHandler
```

## Prerequisites (Homebrew, local defaults)
MySQL, Redis, and RabbitMQ should already be installed and running on default ports (3306, 6379, 5672). The `linkpulse` database should already exist.

If you need to set them up from scratch:
```bash
brew install mysql redis rabbitmq
brew services start mysql
brew services start redis
brew services start rabbitmq

# create the database (adjust user/password as needed)
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS linkpulse;"
```

Quick checks:
```bash
brew services list | grep -E 'mysql|redis|rabbitmq'
mysql -uroot -p"${DB_PASSWORD:-}" -e "SHOW DATABASES LIKE 'linkpulse';"
redis-cli ping                      # PONG
rabbitmqctl status | head -n 5      # node running
```

## Configuration
All config is in `src/main/resources/application.yml`.
- MySQL password is read from env var `DB_PASSWORD` (defaults to empty): `${DB_PASSWORD:}`
- RabbitMQ uses default local guest/guest.
- Redis uses localhost:6379.

## Run the app
```bash
cd /Users/walkover/Downloads/Learn_project
export DB_PASSWORD="${DB_PASSWORD:-}"   # set if your root MySQL user has a password
mvn spring-boot:run
```
The app starts on `http://localhost:8080`. On startup it connects to MySQL, Redis, and RabbitMQ and auto-creates/updates tables.

## API

### 1. Create a short URL
```bash
curl -i -X POST http://localhost:8080/api/urls \
  -H "Content-Type: application/json" \
  -d '{"url":"https://example.com/some/long/path"}'
```
Returns `201` with `{ "shortCode", "shortUrl", "originalUrl" }`.

### 2. Redirect
```bash
curl -i http://localhost:8080/<shortCode>
```
Returns `302` with `Location: <originalUrl>`. Logs `CACHE HIT`/`CACHE MISS`. Publishes a click event to RabbitMQ.

### 3. Analytics
```bash
curl -s http://localhost:8080/api/urls/<shortCode>/analytics
```
Returns `{ "shortCode", "totalClicks", "recentClicks": [ ... ] }` (latest 10, newest first). Unknown code returns `404`.

## demo.sh walkthrough
`demo.sh` runs an end-to-end demo against a running local app (port 8080). It:
1. Checks Redis/MySQL reachability (basic sanity checks).
2. Creates a short URL via `POST /api/urls` and prints the response.
3. Calls the short URL twice to show the redirect (and you can see `CACHE MISS` then `CACHE HIT` in app logs).
4. Waits briefly for the async consumer, then fetches analytics.
5. Shows a 404 case for an unknown code.

Run it:
```bash
# terminal 1: start the app
mvn spring-boot:run

# terminal 2:
chmod +x demo.sh
./demo.sh
```

## Notes
- Redirect uses HTTP 302 (not 301) so browsers don't permanently cache the redirect and every click reaches the server.
- Click publishing is wrapped in try/catch so a RabbitMQ failure never breaks redirects.
- Short-code collisions are handled by retrying generation (max 5) against the DB unique constraint.
