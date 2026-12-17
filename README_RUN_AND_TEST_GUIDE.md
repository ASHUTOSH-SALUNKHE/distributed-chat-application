# Complete Guide: Running & Testing Chat Application Microservices

This guide covers everything required to start all Docker infrastructure, observability services, and Spring Boot microservices, followed by an end-to-end testing walkthrough using **Postman** and **WebSocket STOMP**.

---

## 1. System Architecture & Ports

### Infrastructure & Reverse Proxy (Docker)
| Service | Container Name | Port(s) | Description |
| :--- | :--- | :--- | :--- |
| **PostgreSQL 16.8** | `chat-postgres` | `127.0.0.1:5433` | Relational databases: `auth_service_chat`, `core_service_chat`, `notification_service_chat` |
| **Redis 7.4** | `chat-redis` | `127.0.0.1:6379` | Password-protected (`chat_redis_dev_2026`) token blacklist, OTP/session store, rate limiting |
| **Apache Cassandra 4.1.8** | `chat-cassandra` | `127.0.0.1:9042` | Wide-column persistent chat message store (`chat_core` keyspace) |
| **Apache Kafka 3.7.0** | `chat-kafka` | `127.0.0.1:9092` (host)<br>`kafka:29092` (Docker) | KRaft-mode broker with dual listeners (`chat-messages`, `chat-read-receipts` topics) |
| **Kafka UI** | `chat-kafka-ui` | `127.0.0.1:8085` | Web UI to inspect Kafka topics, partitions, and messages (`http://localhost:8085`) |
| **Mailpit** | `chat-mailpit` | `127.0.0.1:1025` (SMTP)<br>`127.0.0.1:8025` (UI) | Local SMTP & web inbox for OTP and notification emails (`http://localhost:8025`) |
| **Nginx 1.27** | `nginx-lb` | `127.0.0.1:8088` | Reverse proxy / load balancer with security headers, rate limiting, and WebSocket proxy |

### Observability Stack (Docker)
| Service | Container Name | Port(s) | URL / Role |
| :--- | :--- | :--- | :--- |
| **Prometheus** | `chat-prometheus` | `127.0.0.1:9090` | Metrics scraper & alert evaluator (`http://localhost:9090`) |
| **Grafana** | `chat-grafana` | `127.0.0.1:3000` | Pre-provisioned dashboards & trace/log correlation (`http://localhost:3000`, default `admin`/`admin`) |
| **Tempo** | `chat-tempo` | `127.0.0.1:3200` | Distributed trace storage & span-metrics generator (`http://localhost:3200`) |
| **Loki** | `chat-loki` | `127.0.0.1:3100` | Centralized OTLP log aggregation (`http://localhost:3100`) |
| **OTel Collector** | `chat-otel-collector` | `4317` (gRPC), `4318` (HTTP), `8889` (metrics) | Receives OTLP traces, logs, & metrics from Spring Boot services |

### Microservices (Spring Boot)
| Microservice | Port | Startup Order | Role |
| :--- | :--- | :--- | :--- |
| **EUREKA-SERVICE** | `8761` | **1st** | Service registry & discovery dashboard (`http://localhost:8761`) |
| **API-GATEWAY-SERVICE** | `7070` | **2nd** | Single entry point, JWT validation, header injection, WebSocket STOMP proxy, circuit breaking |
| **AUTH-SERVICE** | `8082` | **3rd** | Turnstile captcha, OTP registration/reset, JWT login/refresh/logout, user lookup/search |
| **CORE-SERVICE** | `8083` | **4th** | Conversations (PostgreSQL), chat messages (Cassandra), WebSocket STOMP broker, Kafka publisher |
| **NOTIFICATION-SERVICE** | `8084` | **5th** | Kafka consumer for `chat-messages`, SMTP email dispatch, notification history (PostgreSQL) |

---

## 2. Security Architecture

1. **Zero-Trust Internal Routing**:
   - Clients only communicate with **API Gateway (`http://localhost:7070`)** or **Nginx (`http://localhost:8088`)**.
   - API Gateway validates the JWT signature (`SPRING_JWT_SECRET`), verifies token revocation against Redis, and strips/re-injects trusted headers (`X-User-Id`, `X-User-Email`, `X-User-Role`) along with `X-Gateway-Internal-Secret` (`dev-gateway-internal-secret-change-in-prod-2026`).
   - Downstream services (`CORE-SERVICE`, `NOTIFICATION-SERVICE`) enforce `InternalGatewayFilter` to reject direct requests missing the internal secret (while permitting `/actuator/**` for Prometheus).
2. **Edge Hardening (Nginx)**:
   - `server_tokens off`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, IP rate-limiting (`limit_req_zone`), and `127.0.0.1` host port binding in local Docker Compose.
3. **Database & Cache Isolation**:
   - Separate PostgreSQL databases (`auth_service_chat`, `core_service_chat`, `notification_service_chat`) initialized via `init-db.sql`.
   - Password-authenticated Redis (`chat_redis_dev_2026`) with AOF persistence and `allkeys-lru` eviction.

---

## 3. Single-Command Startup & Shutdown

### Option A: One-Command Full Stack Startup (Recommended)
Make sure Docker Desktop is running, then run a single command from the workspace root:

```powershell
.\start-services.ps1
```
*(Or from Command Prompt / Explorer: `start-all.bat`)*

What this single command automatically does:
1. Loads `.env` (if present; copy `.env.example` to `.env` if customizing credentials).
2. Starts all Docker infrastructure & observability containers (`docker compose up -d`).
3. Waits for `chat-postgres`, `chat-redis`, `chat-cassandra`, and `chat-kafka` to become healthy.
4. Starts `EUREKA-SERVICE` (`8761`) first and waits for `/actuator/health`.
5. Launches `API-GATEWAY-SERVICE` (`7070`), `AUTH-SERVICE` (`8082`), `CORE-SERVICE` (`8083`), and `NOTIFICATION-SERVICE` (`8084`) **simultaneously in parallel** and confirms every `/actuator/health` endpoint is `UP`.

Useful flags:
- `.\start-services.ps1 -Background` — Run all 5 microservices headless in the background (logs saved to `logs/<service>.log`).
- `.\start-services.ps1 -ResetDb` — Reset Docker volumes (`docker compose down -v`) and start fresh.
- `.\start-services.ps1 -Restart` — Stop any already-running service listeners on ports `8761, 7070, 8082, 8083, 8084` before starting.

To stop all 5 microservices in one command:
```powershell
.\stop-services.ps1
# Or also stop Docker containers:
.\stop-services.ps1 -IncludeDocker
```

---

### Option B: Manual Startup (Separate Terminals)
If you prefer starting manually:

1. Start Docker infrastructure (use `docker compose down -v` first if resetting databases):
   ```powershell
   docker compose up -d
   ```
2. Start microservices in order:
   - **Eureka Service (1st)**: `cd EUREKA-SERVICE; .\mvnw.cmd spring-boot:run`
   - **API Gateway Service (2nd)**: `cd API-GATEWAY-SERVICE; .\mvnw.cmd spring-boot:run`
   - **Auth Service (3rd)**: `cd AUTH-SERVICE; .\mvnw.cmd spring-boot:run`
   - **Core Service (4th)**: `cd CORE-SERVICE; .\mvnw.cmd spring-boot:run`
   - **Notification Service (5th)**: `cd NOTIFICATION-SERVICE; .\mvnw.cmd spring-boot:run`

---

## 4. Postman Setup

Import both files from the workspace root into **Postman**:
1. `Chat_Application_Postman_Collection.json`
2. `Chat_Application_Local.postman_environment.json`

Select **`Chat Application - Local`** in Postman's top-right environment selector.

---

## 5. End-to-End Testing Workflow

### Phase 1: Gateway & User Registration / Login (Alice & Bob)
1. **`1.1 Check Gateway Status`**: `GET {{baseUrl}}/api/gateway` -> `200 OK`.
2. **`2.1 Verify Captcha`**: `POST {{baseUrl}}/api/auth/captcha/verify` using Cloudflare's always-pass test token (`1x0000000000000000000000000000000AA`). Automatically saves `registrationToken`.
3. **`2.2 Register User (Alice)`**: `POST {{baseUrl}}/api/auth/register` (`alice@example.com` / `Password@123`).
4. **Fetch Alice's OTP from Mailpit**: Open [http://localhost:8025](http://localhost:8025), copy the 6-digit OTP, and run **`2.4 Verify Registration OTP (Alice)`**.
5. **`2.5 Login (Alice)`**: Saves `accessToken` and `aliceUserId`.
6. Repeat **`2.7`–`2.9`** for **Bob** (`bob@example.com` / `Password@123`) using a fresh `registrationToken` from `2.1`. Saves `bobAccessToken` and `bobUserId`.
7. **User Profile & Discovery**:
   - `2.10 Get Current User Profile`: `GET {{baseUrl}}/api/users/me`
   - `2.11 Lookup User by Email`: `GET {{baseUrl}}/api/users/lookup?email=bob@example.com`
   - `2.12 Search Users`: `GET {{baseUrl}}/api/users/search?q=bob`

### Phase 2: Conversations & Real-Time WebSocket STOMP Chat
1. **`3.1 Start / Retrieve Conversation (Alice with Bob)`**:
   - `POST {{baseUrl}}/api/core/chat/conversations` -> saves `conversationId`.
2. **Send Messages via WebSocket STOMP (Through API Gateway or Nginx)**:
   - REST `POST /api/core/chat/messages` is intentionally removed; all messages are sent over persistent WebSocket STOMP connections.
   - **Connect via API Gateway**:
     ```text
     ws://localhost:7070/ws-chat?access_token={{accessToken}}
     ```
   - **Or connect via Nginx Reverse Proxy**:
     ```text
     ws://localhost:8088/ws-chat?access_token={{accessToken}}
     ```
   - **Subscribe to STOMP destinations**:
     - `/topic/conversations/{{conversationId}}` (conversation broadcast)
     - `/user/queue/messages` (direct recipient delivery)
     - `/user/queue/message-sent` (sender confirmation)
   - **Send STOMP frame to `/app/chat.send`**:
     ```json
     {
       "conversationId": "{{conversationId}}",
       "recipientId": "{{bobUserId}}",
       "recipientEmail": "bob@example.com",
       "content": "Hey Bob! Real-time message via API Gateway WebSocket STOMP."
     }
     ```
3. **`3.2 Get User Conversations`**: `GET {{baseUrl}}/api/core/chat/conversations` -> returns conversation summaries.
4. **`3.3 Get Messages from Cassandra Store`**: `GET {{baseUrl}}/api/core/chat/conversations/{{conversationId}}/messages` -> returns chronological message history and saves `messageId` & `sentAt` of the latest message.
5. **`3.4 Mark Message as Read`**: `PATCH {{baseUrl}}/api/core/chat/conversations/{{conversationId}}/messages/{{messageId}}/read?sentAt={{sentAt}}` (using `bobAccessToken`).

### Phase 3: Notification Verification
1. **`4.1 Notification Service Health Check`**: `GET {{baseUrl}}/api/notifications/health`
2. **`4.2 Notification History`**: `GET {{baseUrl}}/api/notifications/history`
3. **Check Mailpit UI**: [http://localhost:8025](http://localhost:8025) to inspect the notification email triggered by Kafka.

---

## 6. Observability & Monitoring URLs

| Tool | URL | Notes |
| :--- | :--- | :--- |
| **Grafana** | [http://localhost:3000](http://localhost:3000) | Login: `admin` / `admin`. Pre-provisioned dashboards under **Chat Platform**: *Chat Platform Overview* & *Microservices Health and Logs*. |
| **Prometheus** | [http://localhost:9090](http://localhost:9090) | Scrapes all 5 Spring Boot `/actuator/prometheus` targets + OTel Collector (`8889`), evaluates `alert-rules.yml`. |
| **Tempo** | [http://localhost:3200](http://localhost:3200) | Query distributed traces directly inside Grafana -> Explore -> **Tempo**. |
| **Loki** | [http://localhost:3100](http://localhost:3100) | Query structured OTLP logs directly inside Grafana -> Explore -> **Loki**. |
| **Kafka UI** | [http://localhost:8085](http://localhost:8085) | Inspect `chat-messages` and `chat-read-receipts` topics & consumer groups. |
| **Mailpit** | [http://localhost:8025](http://localhost:8025) | Inspect OTP & chat notification emails. |
| **Eureka** | [http://localhost:8761](http://localhost:8761) | Service registry dashboard (check `.env.example` / `EUREKA-SERVICE` for basic auth credentials). |

Use Postman folder **`06 - Observability & Actuator`** to verify `/actuator/health` and `/actuator/prometheus` across all 5 services.

---

## 7. Troubleshooting

- **Port or Password Mismatch**: If you previously ran older containers, run `docker compose down -v && docker compose up -d` so PostgreSQL (`init-db.sql`) and Redis (`chat_redis_dev_2026`) re-initialize cleanly.
- **401 Unauthorized**: JWT access tokens expire in 10 minutes (`600` seconds). Re-run `2.5 Login (Alice)` or `2.9 Refresh Token`.
- **403 Forbidden on Downstream Services**: Always call through API Gateway (`7070`) or Nginx (`8088`). Direct calls to `8083`/`8084` are rejected without `X-Gateway-Internal-Secret`.
- **429 Too Many Requests**: Auth rate-limiting uses Redis; wait briefly or clear rate-limit keys in Redis (`docker exec -it chat-redis redis-cli -a chat_redis_dev_2026 FLUSHALL`).
