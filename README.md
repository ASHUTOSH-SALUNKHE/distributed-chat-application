<div align="center">

# Distributed Real-Time Chat Application

**A production-oriented microservices backend built with Java 21, Spring Boot 4.1.1, Spring Cloud 2025.1.3, Apache Kafka (KRaft), Apache Cassandra, PostgreSQL, Redis, WebSocket/STOMP, Resilience4j, and full OpenTelemetry observability.**

[![CI](https://github.com/ASHUTOSH-SALUNKHE/distributed-chat-application/actions/workflows/ci.yml/badge.svg)](https://github.com/ASHUTOSH-SALUNKHE/distributed-chat-application/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.1-6DB33F?logo=springboot&logoColor=white)
![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2025.1.3-6DB33F?logo=spring&logoColor=white)
![Kafka](https://img.shields.io/badge/Apache%20Kafka-3.7.0%20KRaft-231F20?logo=apachekafka&logoColor=white)
![Cassandra](https://img.shields.io/badge/Cassandra-4.1.8-1287B1?logo=apachecassandra&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16.8-4169E1?logo=postgresql&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-7.4-DC382D?logo=redis&logoColor=white)
![Tests](https://img.shields.io/badge/Automated%20Tests-179%20passing-34D399)
![License](https://img.shields.io/badge/License-MIT-38BDF8)

**[Interactive Architecture Website (`docs/`)](https://ashutosh-salunkhe.github.io/distributed-chat-application/)** · **[Run & Test Guide](README_RUN_AND_TEST_GUIDE.md)** · **[Observability Guide](GRAFANA_OBSERVABILITY_GUIDE.md)** · **[Contributing](CONTRIBUTING.md)**

</div>

![Distributed Real-Time Chat Application System Architecture](docs/assets/diagrams/system-architecture.svg)

> **Backend-Only Repository:** This repository intentionally contains only the backend microservices platform, infrastructure definitions, observability stack, Postman suite, and interactive architectural documentation (`docs/`). No frontend source code is included.

---

## Table of Contents

- [Project Overview](#project-overview)
- [Key Features](#key-features)
- [Interactive Architecture Documentation](#interactive-architecture-documentation)
- [Architecture Overview](#architecture-overview)
- [Complete Microservices List](#complete-microservices-list)
- [How Microservices Communicate](#how-microservices-communicate)
- [Real-Time Messaging Flow](#real-time-messaging-flow)
- [Kafka Architecture](#kafka-architecture)
- [Redis Usage](#redis-usage)
- [Cassandra Architecture](#cassandra-architecture)
- [Authentication and Security](#authentication-and-security)
- [Repository Structure](#repository-structure)
- [Prerequisites](#prerequisites)
- [Installation](#installation)
- [Environment Configuration](#environment-configuration)
- [Running the Application](#running-the-application)
- [Running Individual Microservices](#running-individual-microservices)
- [Docker Setup](#docker-setup)
- [API Documentation](#api-documentation)
- [WebSocket / STOMP Testing](#websocket--stomp-testing)
- [Unit & Slice Testing](#unit--slice-testing)
- [Integration & Distributed System Testing](#integration--distributed-system-testing)
- [Observability & Monitoring](#observability--monitoring)
- [Troubleshooting](#troubleshooting)
- [Future Improvements](#future-improvements)
- [Contributing](#contributing)
- [License](#license)

---

## Project Overview

This project implements a **distributed 1-on-1 real-time chat backend** designed to showcase real-world backend engineering patterns:

- **Zero-trust edge gateway** with reactive JWT verification, fail-closed Redis revocation checking, spoofed-header stripping, and constant-time shared-secret enforcement downstream.
- **Horizontally scalable WebSocket/STOMP delivery** without sticky sessions or a Redis user-to-instance table — every `CORE-SERVICE` replica consumes Kafka via its own UUID consumer group.
- **Polyglot persistence** pairing PostgreSQL (transactional metadata, Flyway migrations, atomic idempotency ledger) with Apache Cassandra (partition-scoped chronological chat history).
- **Decoupled asynchronous notifications** with exponential backoff retries, DB-backed deduplication, and dead-letter topics (`.DLT`).
- **End-to-end observability** across Prometheus, Grafana (2 pre-provisioned dashboards), Tempo (W3C traces + service graph), Loki (OTLP logs), and OpenTelemetry Collector.

---

## Key Features

- **5 Spring Boot 4.1.1 / Java 21 Microservices** wired via Netflix Eureka & reactive Spring Cloud Gateway.
- **Cloudflare Turnstile + Salted HMAC-SHA256 OTP** registration & password-reset flows guarded by atomic Redis Lua scripts.
- **Hardened JWT Lifecycle:** HS256 access tokens (`600s`), rotating HTTP-only refresh cookies (`7d` idle / `30d` absolute cap), `ROTATED:` replay/reuse detection, per-JTI logout blacklisting, and user-level revocation timestamps.
- **Idempotent Message Sending:** Sender-scoped atomic `INSERT ... ON CONFLICT DO NOTHING` ledger (`uk_processed_sender_idempotency`) with scheduled 7-day cleanup (`03:00` daily).
- **Cursor-Paginated History & Unread Tracking:** Cassandra reverse-partition scans (`limit` 1–200, `before` cursor) + optimistic-locked PostgreSQL unread counters (`@Version`).
- **STOMP Destination ACLs:** `StompConnectAuthInterceptor` validates conversation participation on `SUBSCRIBE` and restricts `SEND` to `/app/*`.
- **Resilience4j Fault Isolation:** Circuit breakers, GET-only retries, per-route TimeLimiters, and Redis-backed `RequestRateLimiter` on all REST routes (intentionally bypassed on long-lived WebSocket upgrades).
- **179 Automated Tests** passing across 30 test classes without requiring external infrastructure.

---

## Interactive Architecture Documentation

Open the static interactive documentation website inside [`docs/`](docs/index.html) (deployable directly via GitHub Pages using [`.github/workflows/pages.yml`](.github/workflows/pages.yml)):

- **Animated Request-Flow Simulator** (Play, Pause, Prev, Next, Restart, Speed, Fullscreen, clickable node inspector)
- **Dedicated Microservice Detail Pages** for all 5 services with real Java excerpts & layer maps
- **Interactive Distributed Labs:** Kafka partitions & `.DLT`, multi-instance fan-out, Redis keyspace lifecycle, Cassandra partition/cursor explorer, and STOMP frame stepper
- **Optional 3D Architecture Explorer** (lazy-loaded Three.js with automatic 2D canvas & `prefers-reduced-motion` fallback)

Preview locally:

```bash
npx serve docs
# or: python -m http.server -d docs 4173
```

---

## Architecture Overview

```mermaid
flowchart TB
    Client["External Client (REST + STOMP over WS)"]
    Nginx["Nginx Reverse Proxy :8088<br/>(30r/s limit · WS upgrade · security headers)"]

    subgraph Control["Control Plane"]
        EUREKA["EUREKA-SERVICE :8761<br/>HTTP Basic Auth · Registry"]
        GW["API-GATEWAY-SERVICE :7070<br/>WebFlux · JWT · Redis Blacklist · Resilience4j"]
    end

    subgraph Services["Business Microservices"]
        AUTH["AUTH-SERVICE :8082<br/>Turnstile · OTP · JWT · Users"]
        CORE["CORE-SERVICE :8083<br/>Conversations · Cassandra · STOMP · Kafka"]
        NOTIF["NOTIFICATION-SERVICE :8084<br/>Kafka Consumer · SMTP · Audit · DLT"]
    end

    subgraph Data["Data, Messaging & SMTP"]
        REDIS[("Redis 7.4 :6379<br/>Blacklist · Sessions · OTP · Lua RL")]
        PG[("PostgreSQL 16.8 :5433<br/>3 Isolated DBs + Flyway")]
        KFK[["Apache Kafka 3.7.0 :9092 / :29092<br/>KRaft · 3p · .DLT"]]
        CASS[("Cassandra 4.1.8 :9042<br/>chat_core.messages_by_conversation")]
        MAIL["Mailpit SMTP :1025 / UI :8025"]
    end

    Client --> Nginx --> GW
    GW -.->|"lb:// & lb:ws://"| EUREKA
    GW -.->|"fail-closed blacklist + RL"| REDIS
    GW -->|"/api/auth/**, /api/users/**"| AUTH
    GW -->|"/api/core/**, /ws-chat"| CORE
    GW -->|"/api/notifications/**"| NOTIF
    AUTH --> PG
    AUTH --> REDIS
    AUTH -.-> MAIL
    CORE --> PG
    CORE --> CASS
    CORE -->|"afterCommit publish"| KFK
    KFK -.->|"unique UUID fan-out group"| CORE
    KFK -->|"notification-service-group"| NOTIF
    NOTIF --> PG
    NOTIF --> MAIL
```

---

## Complete Microservices List

| Microservice | Port | Stack & Responsibility | Data Store(s) | Automated Tests |
| :--- | :---: | :--- | :--- | :---: |
| **`EUREKA-SERVICE`** | `8761` | Netflix Eureka discovery server, HTTP Basic Auth (unauthenticated Actuator probes), 30s lease renewal / 15s eviction | In-memory registry | **4** |
| **`API-GATEWAY-SERVICE`** | `7070` | Reactive Spring Cloud Gateway (WebFlux), path-traversal rejection, header stripping, JWT + fail-closed Redis blacklist, Resilience4j CB/Retry/TimeLimiter, Redis `RequestRateLimiter` | Redis 7.4 (reactive) | **39** |
| **`AUTH-SERVICE`** | `8082` | Cloudflare Turnstile, salted HMAC-SHA256 OTPs, BCrypt accounts, HS256 JWT issuance, rotating HTTP-only refresh cookies with reuse detection, Lua token-bucket rate limiter, user directory | PostgreSQL (`auth_service_chat`) + Redis 7.4 | **56** |
| **`CORE-SERVICE`** | `8083` | 1:1 conversations, optimistic locking (`@Version`), unread counts, sender-scoped idempotency ledger (7d cleanup), Cassandra history, STOMP broker with `SUBSCRIBE` ACLs, Kafka UUID fan-out | PostgreSQL (`core_service_chat`) + Cassandra (`chat_core`) | **53** |
| **`NOTIFICATION-SERVICE`** | `8084` | Competing Kafka consumer (`notification-service-group`), DB-backed deduplication, XSS-escaped MIME HTML email dispatch, exponential backoff retry (3x) + `.DLT`, user-scoped history API | PostgreSQL (`notification_service_chat`) | **27** |

**Total Verified Tests:** **179 passing** across 30 test classes (0 failures, 0 errors, 0 skipped).

---

## How Microservices Communicate

| Source | Target | Mechanism | Purpose |
| :--- | :--- | :--- | :--- |
| Client → Nginx → Gateway | `API-GATEWAY-SERVICE` | HTTP/1.1 & WebSocket Upgrade | Single public edge (`:8088` via Nginx or `:7070` direct) |
| All 4 services → Eureka | `EUREKA-SERVICE` | Eureka REST (HTTP Basic) | Service registration & registry polling every `5s` |
| Gateway → `AUTH`/`CORE`/`NOTIF` | Business Services | `lb://` HTTP & `lb:ws://` WebSocket | Load-balanced routing with `X-Gateway-Internal-Secret`, `X-User-*`, `X-Correlation-Id` |
| `CORE-SERVICE` → `CORE-SERVICE` replicas | Kafka `chat-messages` & `chat-read-receipts` | Async Pub/Sub (unique UUID group per instance) | Cross-instance WebSocket broadcast without sticky sessions |
| `CORE-SERVICE` → `NOTIFICATION-SERVICE` | Kafka `chat-messages` | Async Competing Consumer (`notification-service-group`) | Decoupled email delivery (each event processed once) |

> **No synchronous service-to-service REST calls exist between `AUTH`, `CORE`, and `NOTIFICATION`.** `AUTH` issues JWTs, Gateway validates them, and `CORE` communicates with `NOTIFICATION` strictly through Kafka.

---

## Real-Time Messaging Flow

![Real-Time Message Delivery Flow](docs/assets/diagrams/message-delivery-flow.svg)

```mermaid
sequenceDiagram
    participant A as Alice (Client)
    participant GW as API Gateway :7070
    participant CA as CORE-SERVICE A
    participant PG as PostgreSQL
    participant CS as Cassandra
    participant K as Kafka (3p)
    participant CB as CORE-SERVICE B
    participant N as NOTIFICATION-SERVICE
    participant B as Bob (Client)

    Note over A,GW: WS Upgrade validated JWT + Redis blacklist, stripped ?access_token
    A->>CA: STOMP SEND /app/chat.send (+ idempotencyKey)
    CA->>PG: Atomic INSERT ... ON CONFLICT DO NOTHING (sender_id, key)
    CA->>CS: Save ChatMessageCassandra ((conv_id), sent_at, msg_id)
    CA->>PG: Update preview + increment Bob unreadCount
    CA-->>A: MESSAGE /user/queue/message-sent (immediate ACK)
    CA->>K: afterCommit() publish ChatMessageEvent (key=conversationId)
    par Broadcast Fan-out (UUID groups)
        K-->>CA: core-service-ws-fanout-<UUID-A>
        K-->>CB: core-service-ws-fanout-<UUID-B>
        CB-->>B: /topic/conversations/{id} & /user/queue/messages
    and Competing Email Consumer
        K-->>N: notification-service-group
        N->>PG: Deduplicate via uk_notification_message_id
        N->>N: Send HTML MIME email via SMTP (3x backoff → .DLT)
    end
```

---

## Kafka Architecture

- **Broker:** Apache Kafka `3.7.0` in **KRaft mode** (no ZooKeeper), dual listeners (`kafka:29092` internal Docker, `localhost:9092` host), `KAFKA_NUM_PARTITIONS=3`.
- **Topics created by `CORE-SERVICE` (`KafkaProducerConfig`):**
  - `chat-messages` (3 partitions, RF=1) + `chat-messages.DLT` (3 partitions, RF=1)
  - `chat-read-receipts` (3 partitions, RF=1) + `chat-read-receipts.DLT` (3 partitions, RF=1)
- **Partition Key:** `conversationId` — guarantees chronological ordering **within the same conversation's partition** (not globally across partitions).
- **Consumer Group Semantics:**
  - `CORE-SERVICE` uses random UUID suffixes (`core-service-ws-fanout-<UUID>`, `core-service-ws-receipts-<UUID>`) with `auto-offset-reset: latest` → **broadcast fan-out** across all replicas without replaying old history on restart (history comes from Cassandra).
  - `NOTIFICATION-SERVICE` uses stable group `notification-service-group` with `auto-offset-reset: earliest` → **competing consumers** so emails are dispatched once per message even when scaled out.
- **Error Handling & DLT:** Both `CORE-SERVICE` (updated in this repo) and `NOTIFICATION-SERVICE` wrap deserializers in `ErrorHandlingDeserializer`, retry `3` times with `ExponentialBackOff(1000L, 2.0)`, and publish poison pills via `DeadLetterPublishingRecoverer` using `DelegatingByTypeSerializer` (preserving raw `byte[]` payloads). `NOTIFICATION-SERVICE` marks `MailAuthenticationException`, `AddressException`, and `IllegalArgumentException` non-retryable so they route directly to `.DLT`.
- **Kafka UI:** Browse topics, partitions, consumer groups, and messages at `http://localhost:8085`.

---

## Redis Usage

> **Important Accuracy Note:** Redis is **not** used to store WebSocket sessions or `USER_ID → SERVER_INSTANCE_ID` mappings in this project. Cross-instance WebSocket delivery uses Kafka fan-out instead.

| Key Pattern | Owner | Type | TTL | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| `blacklist:jti:{jti}` | AUTH (write) · GW (read) | `STRING` | Remaining JWT TTL | Immediate access-token revocation on logout |
| `revoked:user:{userId}` | AUTH (write) · GW (read) | `STRING` (epoch ms) | `600s` | Revokes all pre-timestamp tokens on password reset / reuse attack |
| `registration_token:{uuid}` | AUTH-SERVICE | `STRING` | `5m` | Single-use Turnstile proof consumed via `getAndDelete()` |
| `pending_registration:{sha256}` | AUTH-SERVICE | `STRING` (JSON) | `6m` | Stages BCrypt hash & name awaiting OTP verification |
| `pending_forgot_password:{sha256}` | AUTH-SERVICE | `STRING` (JSON) | `6m` | Stages new password hash awaiting OTP verification |
| `otp:{email}:code\|attempts\|resends` | AUTH-SERVICE | `STRING` / counter | `5m` / `10m` | Salted HMAC-SHA256 OTP with Lua caps (5 tries, 3 resends) |
| `session:{sessionId}` | AUTH-SERVICE | `STRING` (JSON) | `30d` max | Tracks current/previous refresh hash, role, idle & absolute expiry |
| `refresh:{sha256(token)}` | AUTH-SERVICE | `STRING` | `7d` (capped) | Reverse lookup binding + `ROTATED:<sessionId>` reuse sentinel |
| `user_sessions:{userId}` | AUTH-SERVICE | `SET` | `30d` | Index for single-command eviction of all user sessions |
| `rl:tb:{prefix}:{user\|ip}` | AUTH-SERVICE | `HASH` | `window + 1s` | Atomic Lua token-bucket rate limiter (`@RateLimit`) |

Additionally, `API-GATEWAY-SERVICE` uses Spring Cloud Gateway's reactive Redis `RequestRateLimiter` keyed by `userOrIpKeyResolver` (`auth`: 20r/s burst 40, `core`: 50r/s burst 100, `notif`: 30r/s burst 60).

---

## Cassandra Architecture

- **Keyspace:** `chat_core` (`DURABLE_WRITES = true`, `SimpleStrategy`, configurable `CASSANDRA_REPLICATION_FACTOR`, default `1` for local single-node dev).
- **Table:** `messages_by_conversation`

```sql
PRIMARY KEY ((conversation_id), sent_at, message_id)
WITH CLUSTERING ORDER BY (sent_at ASC, message_id ASC)
```

| Column | Role | Description |
| :--- | :--- | :--- |
| `conversation_id` (`UUID`) | Partition Key | Keeps each conversation co-located in one partition for sequential reads |
| `sent_at` (`TIMESTAMP`) | Clustering Key 1 (`ASC`) | Physical chronological order on disk |
| `message_id` (`UUID`) | Clustering Key 2 (`ASC`) | Breaks ties for messages sharing the same timestamp |
| `sender_id`, `sender_email`, `recipient_id`, `recipient_email`, `content`, `status`, `read_at` | Regular Columns | Full message payload and read-receipt lifecycle |

- **Access Patterns:** Reverse partition slice (`ORDER BY sent_at DESC LIMIT ?`, optional `AND sent_at < ?` cursor) reversed to chronological `ASC` in `ChatService`; composite point-read on `(conversation_id, sent_at, message_id)` for read receipts.
- **PostgreSQL Complement:** 3 isolated databases (`auth_service_chat`, `core_service_chat`, `notification_service_chat`) created via `init-db.sql`, versioned with **Flyway**, validated with `ddl-auto: validate`.

---

## Authentication and Security

![Zero-Trust Security Trust Chain](docs/assets/diagrams/security-trust-chain.svg)

- **Gateway Perimeter (`GatewayAuthFilter`):** Rejects traversal/encoded slashes (`400`), strips 6 spoofable headers, enforces fail-closed `404` on unknown routes & direct `/fallback/*`, validates full JWT contract (`iss=chat-auth-service`, `aud=chat-platform`, `token_type=ACCESS`, `exp`, `jti`, `sub`, UUID `userId`, `role`), checks Redis blacklist (fail-closed by default), strips `?access_token=` from WebSocket URIs.
- **Service Boundary (`InternalGatewayFilter` & `WebSocketHandshakeAuthInterceptor`):** Constant-time `MessageDigest.isEqual` check on `X-Gateway-Internal-Secret`; direct access to `:8083` / `:8084` returns `403 JSON` (Actuator health/info/prometheus remain accessible for scraping).
- **STOMP Authorization (`StompConnectAuthInterceptor`):** Ignores client-supplied STOMP identity headers; promotes trusted handshake session `Principal`; checks `ConversationRepository` participation on `SUBSCRIBE /topic/conversations/{id}(/receipts)`; restricts `SEND` to `/app/*`.
- **Auth Hardening:** BCrypt passwords, salted HMAC-SHA256 OTPs, refresh rotation with `ROTATED:` reuse eviction, dummy Turnstile secret rejected when `prod` profile is active.
- See [SECURITY.md](SECURITY.md) for the vulnerability disclosure policy and production hardening checklist.

---

## Repository Structure

```text
distributed-chat-application/
├── EUREKA-SERVICE/                  # Service discovery registry (:8761) + Dockerfile
├── API-GATEWAY-SERVICE/             # Reactive WebFlux edge gateway (:7070) + Dockerfile
├── AUTH-SERVICE/                    # Identity, OTP, JWT, users (:8082) + Flyway + Dockerfile
├── CORE-SERVICE/                    # Chat engine, STOMP, Cassandra, Kafka (:8083) + Flyway + Dockerfile
├── NOTIFICATION-SERVICE/            # Async Kafka email consumer + DLT (:8084) + Flyway + Dockerfile
├── docs/                            # Static interactive architecture website (GitHub Pages)
│   ├── index.html                   # 12-section SPA hub + 5 service views + 3D explorer
│   ├── css/styles.css               # Dark developer-tool theme (responsive, reduced-motion)
│   ├── js/                          # data.js, flow-simulator.js, scenario-visualizers.js, arch-3d.js, app.js
│   └── assets/diagrams/             # SVG architecture, message flow, and security diagrams
├── monitoring/                      # Prometheus, Alert rules, Grafana (2 dashboards), Tempo, Loki, OTel
├── nginx/default.conf               # Reverse proxy / LB (:8088) with WS upgrade & rate limiting
├── .github/
│   ├── workflows/ci.yml             # 5-service Java 21 test matrix + Compose & docs validation
│   ├── workflows/pages.yml          # GitHub Pages auto-deploy from docs/
│   ├── ISSUE_TEMPLATE/              # Bug report & feature request YAML templates
│   └── pull_request_template.md     # PR verification checklist
├── docker-compose.yml               # Default: infra + observability | --profile apps: full stack
├── init-db.sql                      # Creates core_service_chat & notification_service_chat DBs
├── start-services.ps1 / start-all.bat / stop-services.ps1
├── Chat_Application_Postman_Collection.json
├── Chat_Application_Local.postman_environment.json
├── .env.example                     # Safe placeholder environment template
├── CONTRIBUTING.md · SECURITY.md · LICENSE
└── README.md
```

---

## Prerequisites

- **JDK 21** (Eclipse Temurin or Oracle JDK 21)
- **Docker Desktop** with **Compose v2+** (for PostgreSQL, Redis, Cassandra, Kafka, Mailpit, Nginx, and observability)
- **No global Maven required** — each microservice bundles its own Maven Wrapper (`mvnw` / `mvnw.cmd`)
- **Optional:** Postman (for the 6-folder E2E API collection)

---

## Installation

```bash
git clone https://github.com/ASHUTOSH-SALUNKHE/distributed-chat-application.git
cd distributed-chat-application

# Optional: copy env template and customize local credentials
cp .env.example .env    # PowerShell: Copy-Item .env.example .env
```

> **Note:** If you copy `.env.example` to `.env`, make sure `POSTGRES_PASSWORD`, `REDIS_PASSWORD`, `SPRING_JWT_SECRET` (min 32 bytes), `OTP_HMAC_SECRET` (min 32 bytes), `GATEWAY_INTERNAL_SECRET`, and `EUREKA_PASSWORD` are updated consistently before starting services. If `.env` is omitted, `application.yml` and `docker-compose.yml` use matching local-dev defaults.

---

## Environment Configuration

Key variables in [`.env.example`](.env.example):

| Group | Variables | Notes |
| :--- | :--- | :--- |
| PostgreSQL | `POSTGRES_USER`, `POSTGRES_PASSWORD`, `SPRING_DATASOURCE_*` | Host port `5433` → container `5432` |
| Redis | `SPRING_DATA_REDIS_HOST`, `SPRING_DATA_REDIS_PORT`, `REDIS_PASSWORD` | Password auth + AOF enabled |
| Cassandra | `CASSANDRA_CONTACT_POINTS`, `CASSANDRA_PORT`, `CASSANDRA_KEYSPACE`, `CASSANDRA_REPLICATION_FACTOR` | Default `chat_core`, RF=`1` |
| Kafka | `SPRING_KAFKA_BOOTSTRAP_SERVERS`, `KAFKA_ENABLED`, `KAFKA_TOPIC_*` | Host `localhost:9092`, Docker `kafka:29092` |
| Security | `SPRING_JWT_SECRET`, `GATEWAY_INTERNAL_SECRET`, `OTP_HMAC_SECRET` | Must match across participating services |
| Captcha | `TURNSTILE_SITE_KEY`, `TURNSTILE_SECRET_KEY` | Official test keys only for dev (blocked in `prod`) |
| Email | `MAIL_PROVIDER` (`smtp`/`resend`), `SMTP_HOST`, `SMTP_PORT`, `MAIL_FROM` | Local inbox via Mailpit (`:1025` / `:8025`) |
| Observability | `TRACING_SAMPLING_PROBABILITY`, `OTEL_EXPORTER_OTLP_*`, `GRAFANA_ADMIN_*` | Default Grafana login: `admin` / `admin` |

---

## Running the Application

### Option 1: One-Command Startup on Windows (Recommended)

```powershell
# Starts Docker infra + observability, waits for health, launches Eureka then 4 services in parallel:
.\start-services.ps1

# Headless background mode (logs written to logs/<service>.log):
.\start-services.ps1 -Background

# Reset Docker volumes & restart cleanly:
.\start-services.ps1 -ResetDb -Restart

# Stop all microservices (add -IncludeDocker to stop containers too):
.\stop-services.ps1 -IncludeDocker
```

*(Or double-click / run `start-all.bat`.)*

### Option 2: Manual Startup (Cross-Platform)

```bash
# 1. Start infrastructure & observability containers
docker compose up -d

# 2. Wait for postgres, redis, cassandra, kafka to be healthy
docker compose ps

# 3. Start microservices in order (separate terminals):
cd EUREKA-SERVICE       && ./mvnw spring-boot:run   # 1st (:8761)
cd API-GATEWAY-SERVICE  && ./mvnw spring-boot:run   # 2nd (:7070)
cd AUTH-SERVICE         && ./mvnw spring-boot:run   # 3rd (:8082)
cd CORE-SERVICE         && ./mvnw spring-boot:run   # 4th (:8083)
cd NOTIFICATION-SERVICE && ./mvnw spring-boot:run   # 5th (:8084)
```

---

## Running Individual Microservices

```bash
# Run any service independently (ensure its backing infra is running or disabled via env vars)
cd CORE-SERVICE
./mvnw spring-boot:run

# Run CORE-SERVICE with custom port (multi-instance demo)
SERVER_PORT=8086 ./mvnw spring-boot:run
```

---

## Docker Setup

Every microservice ships with a multi-stage `Dockerfile` (`eclipse-temurin:21-jdk-alpine` → `eclipse-temurin:21-jre-alpine`, non-root `appuser`, `/actuator/health` Docker `HEALTHCHECK`, `sed -i 's/\r$//' mvnw` for cross-OS safety).

```bash
# Default: infrastructure + observability only (run Java apps on host)
docker compose up -d

# Full containerized stack INCLUDING all 5 Spring Boot microservices
docker compose --profile apps up -d --build

# Start/rebuild a single containerized service
docker compose --profile apps up -d --build core-service

# Stop containers (keep data volumes)
docker compose --profile apps down

# Stop containers AND delete all persisted volumes
docker compose --profile apps down -v
```

> **Networking Note:** Inside Docker Compose (`--profile apps`), containers communicate via internal DNS names (`postgres:5432`, `redis:6379`, `cassandra:9042`, `kafka:29092`, `mailpit:1025`, `eureka-service:8761`, `otel-collector:4318`).

---

## API Documentation

All business routes are accessed through `http://localhost:7070` (API Gateway) or `http://localhost:8088` (Nginx). Interactive filterable schemas & sample JSON payloads are available in the [API Documentation section of `docs/`](docs/index.html#api).

| Service | Method | Endpoint | Auth |
| :--- | :---: | :--- | :--- |
| Gateway | `GET` | `/api/gateway` | Public |
| Auth | `POST` | `/api/auth/captcha/verify` | Public (`10/400s`) |
| Auth | `POST` | `/api/auth/register`, `/verify-otp`, `/resend-otp` | Public (rate-limited) |
| Auth | `POST` | `/api/auth/login`, `/refresh`, `/logout` | Public / Cookie / Bearer |
| Auth | `POST` | `/api/auth/forgot-password`, `/verify-otp`, `/resend-otp` | Public (rate-limited) |
| Auth | `GET` | `/api/users/me`, `/lookup?email=...`, `/search?q=...` | Bearer JWT |
| Core | `GET` | `/api/core/test`, `/api/core/me` | Gateway JWT |
| Core | `GET` / `POST` | `/api/core/chat/conversations` | Gateway JWT |
| Core | `GET` | `/api/core/chat/conversations/{id}/messages?limit=50&before=...` | Gateway JWT + Participant |
| Core | `PATCH` | `/api/core/chat/conversations/{convId}/messages/{msgId}/read?sentAt=...` | Gateway JWT + Recipient |
| Notification | `GET` | `/api/notifications/health`, `/history?page=0&size=20` | Gateway JWT |
| Notification | `POST` | `/api/notifications/test-mail` | Gateway JWT (Self / Admin) |

*(Actuator endpoints `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, `/actuator/info`, and `/actuator/prometheus` are exposed on all 5 services.)*

---

## WebSocket / STOMP Testing

Connect via Postman WebSocket client or any STOMP 1.2 client:

```text
ws://localhost:7070/ws-chat?access_token=<JWT>
# Or through Nginx:
ws://localhost:8088/ws-chat?access_token=<JWT>
# SockJS fallback:
http://localhost:7070/ws-chat-sockjs?access_token=<JWT>
```

- **Subscribe:** `/topic/conversations/{conversationId}`, `/topic/conversations/{conversationId}/receipts`, `/user/queue/messages`, `/user/queue/message-sent`, `/user/queue/errors`
- **Send to `/app/chat.send`:**
  ```json
  {
    "conversationId": "<uuid>",
    "recipientId": "<bob-user-id>",
    "recipientEmail": "bob@example.com",
    "content": "Hello via STOMP!",
    "idempotencyKey": "cli-uuid-001"
  }
  ```

*(Note: REST `POST /api/core/chat/messages` is intentionally absent — all sends use STOMP.)*

---

## Unit & Slice Testing

Run all 5 services locally (no Docker dependencies required — uses H2 PostgreSQL mode + Flyway, Mockito, MockMvc, and Reactor `StepVerifier`):

```powershell
# PowerShell
foreach ($svc in 'EUREKA-SERVICE','API-GATEWAY-SERVICE','AUTH-SERVICE','CORE-SERVICE','NOTIFICATION-SERVICE') {
  Push-Location $svc
  .\mvnw.cmd test -B
  Pop-Location
}
```

```bash
# macOS / Linux
for svc in EUREKA-SERVICE API-GATEWAY-SERVICE AUTH-SERVICE CORE-SERVICE NOTIFICATION-SERVICE; do
  (cd "$svc" && ./mvnw test -B) || exit 1
done
```

| Microservice | Tests Passed | Highlights |
| :--- | :---: | :--- |
| `EUREKA-SERVICE` | **4** | Context load, Actuator health, HTTP Basic Auth enforcement |
| `API-GATEWAY-SERVICE` | **39** | Path traversal, header stripping, JWT contract, fail-closed Redis blacklist |
| `AUTH-SERVICE` | **56** | Controllers, H2+Flyway repo, OTP Lua scripts, Turnstile, JWT/refresh rotation |
| `CORE-SERVICE` | **53** | Idempotency races, Cassandra pagination, read receipts, STOMP ACLs, DLT serializer |
| `NOTIFICATION-SERVICE` | **27** | DB deduplication, HTML/header escaping, DLT retry policy, user-scoped history |

> **Verified:** All **179 tests** executed and passed on `2026-12-17` with JDK 21.

---

## Integration & Distributed System Testing

Import both files from the repo root into **Postman**:
1. `Chat_Application_Postman_Collection.json` (6 folders: Gateway, Auth/Users, Core Chat, Notifications, Password Reset/Logout, Observability)
2. `Chat_Application_Local.postman_environment.json`

To verify cross-instance WebSocket delivery manually: start a second `CORE-SERVICE` instance (`SERVER_PORT=8086`), connect Alice to `:8083` and Bob to `:8086` (via Gateway `lb:ws://CORE-SERVICE`), and send a STOMP message — confirm delivery across both instances and inspect the two unique `core-service-ws-fanout-*` groups in Kafka UI (`:8085`).

*(Note: Live Docker/E2E container tests were not executed during the automated verification pass because the local Docker Desktop daemon was offline; CI validates `docker-compose.yml` syntax and all 5 Maven test suites.)*

---

## Observability & Monitoring

See [GRAFANA_OBSERVABILITY_GUIDE.md](GRAFANA_OBSERVABILITY_GUIDE.md) for PromQL, TraceQL, and LogQL queries.

| Tool | URL | Role |
| :--- | :--- | :--- |
| **Grafana** | `http://localhost:3000` | Pre-provisioned datasources & 2 dashboards (*Chat Platform Overview*, *Microservices Health and Logs*) |
| **Prometheus** | `http://localhost:9090` | Scrapes all 5 services (`15s`) + 6 alert rules (`ServiceDown`, `HighHttp5xxErrorRate`, `HighApiLatencyP95`, `CircuitBreakerOpen`, `HighJvmHeapUsage`, `EmailNotificationFailures`) |
| **Tempo** | `http://localhost:3200` | W3C traces + span-metrics + service graph |
| **Loki** | `http://localhost:3100` | OTLP log aggregation with `TraceID` link back to Tempo |
| **Kafka UI** | `http://localhost:8085` | Topics, partitions, offsets, consumer groups |
| **Mailpit UI** | `http://localhost:8025` | Local OTP & notification email inbox |
| **Eureka UI** | `http://localhost:8761` | Service registry dashboard (HTTP Basic Auth) |

---

## Troubleshooting

- **Old Container Passwords / Schema:** Run `docker compose down -v && docker compose up -d` so `init-db.sql` and Redis re-initialize cleanly.
- **`401 Unauthorized`:** Access tokens expire in `600s` — re-login or call `POST /api/auth/refresh`. Confirm Redis is healthy (blacklist fails closed).
- **`403 Forbidden` on `:8083` / `:8084`:** Direct calls are intentionally blocked. Route requests through `http://localhost:7070` or `http://localhost:8088`.
- **Cassandra Slow Start:** `chat-cassandra` can take 30–60s to report healthy on first boot; wait before launching `CORE-SERVICE`.
- **`429 Too Many Requests`:** Auth Lua rate limits reside in `rl:tb:*` keys in Redis. Wait for `Retry-After` or flush local dev Redis.

---

## Future Improvements

- **Transactional Outbox / CDC** (e.g., Debezium) to close the dual-write gap between PostgreSQL, Cassandra, and Kafka.
- **External STOMP Relay / Presence & Typing Indicators** for very large concurrent connection counts.
- **Group Chats & Message Attachments** beyond the current 1-on-1 text model.
- **Multi-Node Cassandra (`NetworkTopologyStrategy`, RF=3) & Multi-Peer Eureka** for production HA.
- **Time-Bucketed Cassandra Partitions** to bound partition width for years-long conversations.
- **Testcontainers Integration Suite** covering live PostgreSQL, Cassandra, Redis, and Kafka inside CI.

---

## Contributing

Contributions are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md) before opening a pull request.

## License

Licensed under the [MIT License](LICENSE) — © 2026 Ashutosh Salunkhe.
