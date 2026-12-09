# LinkPulse — Summary and Workflow

## 1) Project summary

**LinkPulse** is a beginner-friendly URL shortener with click analytics built with Spring Boot.

It does three main things:
1. Accepts a long URL and creates a short 7-character code.
2. Redirects `/{shortCode}` to the original URL quickly (Redis cache + MySQL fallback).
3. Records each click asynchronously (RabbitMQ) and stores click events in MongoDB for analytics.

This implementation follows a **polyglot persistence** approach:
- **MySQL** = transactional URL mappings (`short_urls`)
- **Redis** = fast cache for redirects (`url:{shortCode}`)
- **RabbitMQ** = async click-event pipeline
- **MongoDB** = high-volume append-only click event/log documents (`click_events`)

---

## 2) Stack (locked)

- Java 17
- Spring Boot 3.x
- Maven
- Spring Web
- Spring Data JPA (MySQL)
- Spring Data MongoDB (click events)
- Spring Data Redis
- Spring AMQP (RabbitMQ)
- Validation
- MySQL connector
- Config in `src/main/resources/application.yml`

No Lombok, no Docker/Kafka, no auth, no frontend.

---

## 3) Package layout

`com.linkpulse`
- `controller/` — `UrlController`, `RedirectController`, `AnalyticsController`
- `service/` — `UrlService` (business logic)
- `entity/` — `ShortUrl` (JPA/MySQL), `ClickEvent` (Mongo document)
- `repository/` — `ShortUrlRepository` (JPA), `ClickEventRepository` (Mongo)
- `messaging/` — `RabbitConfig`, `ClickPublisher`, `ClickConsumer`
- `dto/` — `CreateUrlRequest`, `CreateUrlResponse`, `ClickMessage`, `AnalyticsResponse`
- `exception/` — `NotFoundException`, `GlobalExceptionHandler`

---

## 4) What each component does

### Spring Boot
- Entry point: `LinkPulseApplication` (`@SpringBootApplication`).
- Starts embedded Tomcat, auto-configures beans from dependencies + `application.yml`.
- Scans `com.linkpulse` for controllers/services/repositories/components.

### MySQL (source of truth for URLs)
- Stores URL mappings in `short_urls`:
  - `id` (PK, auto increment)
  - `short_code` (unique, indexed, 7 chars)
  - `original_url`
  - `created_at`
- Why MySQL here: URL mapping needs strong consistency and a unique constraint on `short_code` (collision safety).

### Redis (redirect cache)
- Caches `url:{shortCode} -> originalUrl` for 1 hour (TTL).
- Cache-aside pattern:
  - read Redis first
  - on miss, read MySQL, then write Redis with TTL
- Redis failures are **caught and logged**; redirect falls back to MySQL (cache outage must not break redirects).

### RabbitMQ (async click pipeline)
- Decouples redirect response from click persistence.
- Direct exchange topology:
  - Exchange: `click.exchange`
  - Queue: `click.queue` (durable)
  - Routing key: `click.recorded`
  - DLX/DLQ: `click.dlx` / `click.dlq` (failed messages go to DLQ)
- Message is JSON (`ClickMessage`) using `Jackson2JsonMessageConverter`.
- Publisher publishes before returning redirect, but publish is async and failure is logged (redirect still returns 302).

### MongoDB (click event/log store)
- Stores click events in `click_events` collection (`ClickEvent` as `@Document`).
- Why Mongo for clicks:
  - append-only, high write volume
  - flexible schema (easy to add fields like device/country/ip/utm later)
  - good fit for event/log data and analytics queries
- Fields stored: `message_id` (unique), `short_code` (indexed), `clicked_at`, `user_agent`, `referrer`.
- Deduplication: `message_id` UUID + unique index + consumer duplicate check.

---

## 5) Data model

### MySQL: `short_urls` (JPA entity `ShortUrl`)
- `id` BIGINT PK
- `short_code` VARCHAR(7), unique + indexed
- `original_url` VARCHAR(2048)
- `created_at` DATETIME

### MongoDB: `click_events` (document `ClickEvent`)
- `_id` (Mongo ObjectId/String)
- `message_id` (unique, indexed) — dedupe key
- `short_code` (indexed)
- `clicked_at` (datetime)
- `user_agent`
- `referrer`

### Redis key
- `url:{shortCode}` -> original URL string (TTL 1 hour)

### RabbitMQ message (`ClickMessage`)
```json
{
  "messageId": "uuid",
  "shortCode": "aB3xY9k",
  "timestamp": 1765100000000,
  "userAgent": "Mozilla/5.0 ...",
  "referrer": "https://example.com"
}
```

---

## 6) API endpoints

### 1. Create short URL
- `POST /api/urls`
- Request:
```json
{ "url": "https://example.com/some/long/path" }
```
- Behavior:
  - validates URL is `http`/`https`
  - generates 7-char base62 code (`SecureRandom`)
  - saves to MySQL
  - retries on unique collision (max 5)
  - returns `201`
- Response:
```json
{
  "shortCode": "aB3xY9k",
  "shortUrl": "http://localhost:8080/aB3xY9k",
  "originalUrl": "https://example.com/some/long/path"
}
```

### 2. Redirect
- `GET /{shortCode}` (only 7-char base62 path: `[a-zA-Z0-9]{7}`)
- Behavior:
  - Redis lookup first (`CACHE HIT` / `CACHE MISS` logged)
  - on miss: load MySQL, cache in Redis (TTL 1h)
  - unknown code -> 404 JSON
  - publishes click event (async, safe on failure)
  - returns **302** with `Location` header (never 301)

### 3. Analytics
- `GET /api/urls/{shortCode}/analytics`
- Behavior:
  - 404 if short code does not exist
  - reads click stats from MongoDB
- Response:
```json
{
  "shortCode": "aB3xY9k",
  "totalClicks": 12,
  "recentClicks": [
    {
      "clickedAt": "2026-12-07T10:15:30",
      "userAgent": "Mozilla/5.0 ...",
      "referrer": "https://twitter.com"
    }
  ]
}
```
`recentClicks` returns latest 10, newest first.

---

## 7) End-to-end workflow (text diagram)

### A. Create short URL
```text
Client
  | POST /api/urls {url}
  v
UrlController (@Valid)
  v
UrlService
  - trim + validate http/https URL
  - generate 7-char base62 code
  - save ShortUrl to MySQL (retry on unique collision, max 5)
  v
MySQL short_urls
  v
201 JSON {shortCode, shortUrl, originalUrl}
```

### B. Redirect + click tracking
```text
Browser
  | GET /{shortCode}
  v
RedirectController (path pattern [a-zA-Z0-9]{7})
  v
UrlService.resolveOriginalUrl(shortCode)
  |-- Redis GET url:{shortCode}
  |     |-- HIT  -> log CACHE HIT -> return URL
  |     `-- MISS -> log CACHE MISS -> MySQL lookup -> Redis SET (TTL 1h) -> return URL
  |        (Redis GET/SET errors are caught/logged; MySQL fallback still used)
  |
  |-- build ClickMessage(messageId UUID, shortCode, timestamp, userAgent, referrer)
  |-- ClickPublisher.publishClick() [async]
  |     `-- RabbitTemplate.convertAndSend(click.exchange, click.recorded, message)
  |         (publish failure is caught/logged; redirect is NOT broken)
  v
HTTP 302 Location: originalUrl

RabbitMQ click.queue (durable, DLQ configured)
  v
ClickConsumer (@RabbitListener)
  - validate messageId / dedupe by messageId
  - trim userAgent/referrer to max lengths
  - save ClickEvent document to MongoDB
  - on unexpected error: log + rethrow (message rejected; goes to DLQ because requeue disabled)
  v
MongoDB click_events
```

### C. Analytics
```text
Client
  | GET /api/urls/{shortCode}/analytics
  v
AnalyticsController -> UrlService.getAnalytics()
  - verify short code exists in MySQL (else 404)
  - countByShortCode() from MongoDB
  - findTop10ByShortCodeOrderByClickedAtDesc() from MongoDB
  v
JSON {shortCode, totalClicks, recentClicks[]}
```

---

## 8) Important design decisions (and why)

- **302 redirect (not 301):** prevents permanent browser/proxy caching so every click reaches the server and can be tracked.
- **Cache-aside Redis:** simple and reliable; MySQL remains source of truth. TTL bounds staleness.
- **Redis failure fallback:** redirect should still work if Redis is down (log warning, read from MySQL).
- **Async click recording via RabbitMQ:** keeps redirect fast and decouples persistence from user-facing response.
- **Publish failure does not break redirect:** analytics is best-effort relative to redirect; user still gets redirected.
- **Message dedupe (`messageId` + unique index):** protects against duplicate inserts on redelivery/crash-after-insert scenarios.
- **DLQ + no requeue:** poison/bad messages don’t loop forever in `click.queue`.
- **Trim userAgent/referrer:** prevents oversized headers from causing repeated DB validation failures.
- **Path pattern for short code:** avoids catching routes like `/favicon.ico`.
- **Constructor injection everywhere:** explicit dependencies, easy to test.
- **Global JSON error handler:** consistent 400/404/500 responses; unhandled exceptions are logged.

---

## 9) Redis eviction setting (cache-only instance)

Because this Redis instance is used as a cache, use LFU eviction with a memory cap:

`~/tools/redis-linkpulse.conf`
```conf
maxmemory 256mb
maxmemory-policy allkeys-lfu
```

Why `allkeys-lfu`: keeps frequently opened short links and evicts rarely used ones (fits this workload better than `volatile-ttl`).

Apply/check commands:
```bash
~/tools/redis-7.2.6/src/redis-cli CONFIG SET maxmemory 256mb
~/tools/redis-7.2.6/src/redis-cli CONFIG SET maxmemory-policy allkeys-lfu
~/tools/redis-7.2.6/src/redis-cli CONFIG GET maxmemory maxmemory-policy
```

Restart Redis with config:
```bash
~/tools/redis-7.2.6/src/redis-cli shutdown nosave
~/tools/redis-7.2.6/src/redis-server ~/tools/redis-linkpulse.conf
~/tools/redis-7.2.6/src/redis-cli ping
```

---

## 10) How to run locally (this machine setup)

> This machine had no system Java/Maven/Homebrew services. Local tools were installed under `~/tools`.

### Start services

Redis (with eviction config):
```bash
~/tools/redis-7.2.6/src/redis-server ~/tools/redis-linkpulse.conf
~/tools/redis-7.2.6/src/redis-cli ping
```

MySQL:
```bash
~/tools/mysql-8.0.35-macos13-x86_64/bin/mysqld_safe --basedir="$HOME/tools/mysql-8.0.35-macos13-x86_64" --datadir="$HOME/tools/mysql-data" --port=3306 --socket="$HOME/tools/mysql.sock" >"$HOME/tools/mysql-run.log" 2>&1 &
~/tools/mysql-8.0.35-macos13-x86_64/bin/mysqladmin --socket="$HOME/tools/mysql.sock" -uroot ping
~/tools/mysql-8.0.35-macos13-x86_64/bin/mysql --socket="$HOME/tools/mysql.sock" -uroot -e "CREATE DATABASE IF NOT EXISTS linkpulse;"
```

RabbitMQ:
```bash
export PATH="$HOME/tools/erlang/bin:$HOME/tools/rabbitmq_server-3.13.7/sbin:$PATH"
export RABBITMQ_LOG_BASE="$HOME/tools/rabbitmq-log"
export RABBITMQ_MNESIA_BASE="$HOME/tools/rabbitmq-mnesia"
export RABBITMQ_NODENAME="rabbit@localhost"
mkdir -p "$RABBITMQ_LOG_BASE" "$RABBITMQ_MNESIA_BASE"
~/tools/erlang/erts-14.2.5.15/bin/epmd -daemon
rabbitmq-server -detached
rabbitmqctl -n rabbit@localhost status
```

MongoDB:
```bash
~/tools/mongodb-macos-x86_64-7.0.14/bin/mongod --dbpath ~/tools/mongodb-data --port 27017 --fork --logpath ~/tools/mongodb-logs/mongod.log
lsof -nP -iTCP:27017 -sTCP:LISTEN
```

### Run the app
```bash
cd ~/Downloads/Learn_project
export JAVA_HOME="$HOME/tools/jdk-17.0.13+11/Contents/Home"
export PATH="$JAVA_HOME/bin:$HOME/tools/apache-maven-3.9.9/bin:$PATH"
export DB_PASSWORD=""
mvn spring-boot:run
```

App URL: `http://localhost:8080`

---

## 11) Test and manual verification

### Unit tests
```bash
cd ~/Downloads/Learn_project
export JAVA_HOME="$HOME/tools/jdk-17.0.13+11/Contents/Home"
export PATH="$JAVA_HOME/bin:$HOME/tools/apache-maven-3.9.9/bin:$PATH"
mvn test
```

Covered tests include:
- URL creation (valid/invalid, collision retry, max retry failure)
- Redis cache hit/miss + Redis-down fallback to MySQL
- Analytics lookup/count/recent clicks
- RabbitMQ publish success + publish failure swallowed (async)
- Controller validation/error responses (400/201)

### Manual API checks
```bash
# create
curl -s -X POST http://localhost:8080/api/urls \
  -H "Content-Type: application/json" \
  -d '{"url":"https://example.com"}'

# redirect (replace CODE)
curl -i http://localhost:8080/CODE

# analytics
curl -s http://localhost:8080/api/urls/CODE/analytics

# errors
curl -i -X POST http://localhost:8080/api/urls -H "Content-Type: application/json" -d '{"url":"ftp://bad"}'
curl -i http://localhost:8080/api/urls/doesnotexist123/analytics
```

---

## 12) Useful local inspection commands

MySQL (open shell):
```bash
~/tools/mysql-8.0.35-macos13-x86_64/bin/mysql --socket="$HOME/tools/mysql.sock" -uroot -D linkpulse
```

Redis (open shell):
```bash
~/tools/redis-7.2.6/src/redis-cli
```

MongoDB (open shell):
```bash
~/tools/mongosh-2.3.2-darwin-x64/bin/mongosh --port 27017 linkpulse
```

RabbitMQ queues:
```bash
export PATH="$HOME/tools/erlang/bin:$HOME/tools/rabbitmq_server-3.13.7/sbin:$PATH"
export RABBITMQ_LOG_BASE="$HOME/tools/rabbitmq-log"
export RABBITMQ_MNESIA_BASE="$HOME/tools/rabbitmq-mnesia"
export RABBITMQ_NODENAME="rabbit@localhost"
rabbitmqctl -n rabbit@localhost list_queues name messages consumers
```

---

## 13) Notes / operational cautions

- `spring.jpa.hibernate.ddl-auto` and DB/RabbitMQ credentials are env-configurable; use safer values on shared machines (`JPA_DDL_AUTO=validate`, non-root DB user, non-guest RabbitMQ user).
- If RabbitMQ `click.queue` existed before DLQ args were added, delete/recreate the queue once (queue arg mismatch) before restarting the app.
- Old MySQL `click_events` table (if present from earlier version) is unused after Mongo migration.
- System Java was not installed on this machine; use the local JDK/Maven paths shown above.
