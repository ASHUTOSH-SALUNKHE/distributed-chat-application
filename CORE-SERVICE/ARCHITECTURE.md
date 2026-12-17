# CORE-SERVICE — High-Level Design & Architecture

> [!NOTE]
> **Updated Status Notice:** This snapshot was originally generated on `2026-12-09`. Several gaps listed below have since been **implemented in source** — including Flyway migrations (`V1`–`V2`) with `ddl-auto: validate`, removal of legacy `chat_messages`, constant-time `MessageDigest.isEqual` secret verification, STOMP `SUBSCRIBE` participant ACLs, sender-scoped idempotency (`uk_processed_sender_idempotency`) with scheduled 7-day cleanup (`ProcessedMessageCleanupTask`), `REQUIRES_NEW` concurrent conversation creation handling, unread counters with `@Version` optimistic locking, reverse-scan Cassandra cursor pagination (`limit` 1–200, `before`), Actuator/Prometheus/OpenTelemetry tracing, Kafka `.DLT` recovery with `DelegatingByTypeSerializer`, and virtual-thread fallback broadcasting.
>
> For the latest source-verified documentation covering all 5 microservices, see [`../README.md`](../README.md) and the interactive website at [`../docs/index.html`](../docs/index.html).

> **Scope:** Architectural notes for the `CORE-SERVICE` microservice in the Chat Application platform.
>
> **Implementation:** Java 21 · Spring Boot 4.1.1 · Spring Cloud 2025.1.3 · Maven · port `8083`.

---

## 1. Executive summary

`CORE-SERVICE` is the **chat engine** of the platform. It owns:

- **Conversation metadata** (participants, preview/last message, timestamps) — stored in **PostgreSQL**.
- **Message history** (append-heavy, ordered per conversation) — stored in **Apache Cassandra**.
- **Real-time delivery** to browsers over **WebSocket/STOMP** with an in-memory broker.
- **Cross-instance fan-out and external integration** over **Apache Kafka** (`chat-messages`, `chat-read-receipts`).
- **Idempotent message sending** via a PostgreSQL ledger with an atomic claim.
- **Trust-boundary enforcement**: it rejects all direct traffic that does not carry a gateway-injected internal secret and trusted user headers.

It is deliberately **stateless at the process level** (user identity is in a `ThreadLocal` / STOMP session, broker state is per-JVM but not authoritative), so it can be scaled horizontally. Cross-instance correctness is achieved with Kafka broadcast-style consumer groups, not with sticky sessions or an external broker.

Modes of operation: **1-on-1 chat**. Group chats are explicitly listed as a future module.

---

## 2. System context

### 2.1 Where CORE-SERVICE sits

```mermaid
flowchart TB
    Client["Browser / Postman<br/>(JWT bearer + STOMP over WS)"]
    Nginx["Nginx reverse proxy :8088<br/>(upstream: 2 gateway instances)"]

    subgraph Edge["Edge / Control plane"]
        GW1["API-GATEWAY-SERVICE :7070"]
        GW2["API-GATEWAY-SERVICE :7071"]
        EUREKA["EUREKA-SERVICE :8761<br/>service discovery"]
    end

    subgraph Apps["Business services"]
        AUTH["AUTH-SERVICE :8082<br/>register / OTP / login / JWT"]
        CORE["CORE-SERVICE :8083<br/>conversations, messages, WS, Kafka"]
        NOTIF["NOTIFICATION-SERVICE :8084<br/>email notifications"]
    end

    subgraph Infra["Infrastructure"]
        PG[("PostgreSQL :5432<br/>auth_service_chat + core_service_chat")]
        CASS[("Apache Cassandra :9042<br/>keyspace chat_core")]
        KFK[["Apache Kafka :9092 (KRaft)<br/>chat-messages / chat-read-receipts"]]
        REDIS[("Redis :6379<br/>blacklist / OTP / rate limit")]
        MAIL["Mailpit :1025 / :8025<br/>local SMTP + inbox"]
    end

    Client --> Nginx --> GW1 & GW2
    GW1 & GW2 -.->|"lb:// + registry"| EUREKA
    GW1 & GW2 -->|"/api/auth/**"| AUTH
    GW1 & GW2 -->|"/api/core/**<br/>JWT validated, headers injected"| CORE
    GW1 & GW2 -->|"/api/notifications/**"| NOTIF
    AUTH --> PG
    AUTH --> REDIS
    AUTH --> MAIL
    CORE --> PG
    CORE --> CASS
    CORE -->|"publish events"| KFK
    KFK -->|"notification-service-group"| NOTIF
    NOTIF --> MAIL
    AUTH & CORE & NOTIF & GW1 & GW2 -.->|"register / fetch"| EUREKA
```

### 2.2 Responsibilities by component

| Component | Port | Role in relation to CORE-SERVICE |
|---|---|---|
| Nginx | 8088 | Load balances across two gateway instances; no direct path to 8083. |
| API-GATEWAY-SERVICE | 7070 / 7071 | Single entry point. Validates JWT, **strips spoofed identity headers**, injects `X-Gateway-Internal-Secret`, `X-User-Id`, `X-User-Email`, `X-User-Role`; applies circuit breaker, 3 retries, 4s time limit, 5s read timeout. Routes `/api/core/**` via Eureka `lb://CORE-SERVICE`. |
| EUREKA-SERVICE | 8761 | Service registry; CORE-SERVICE registers as `CORE-SERVICE` with `prefer-ip-address`, 30s renewal / 90s expiry. |
| AUTH-SERVICE | 8082 | Issues the JWT consumed by the gateway; owns users table in PostgreSQL. CORE-SERVICE trusts only gateway claims, never the token itself. |
| NOTIFICATION-SERVICE | 8084 | Separate Kafka consumer group `notification-service-group` on `chat-messages`; sends "new message" emails. CORE-SERVICE does not call it synchronously. |
| PostgreSQL | 5432 | CORE-SERVICE database `core_service_chat` (conversations, idempotency ledger). |
| Cassandra | 9042 | Keyspace `chat_core`, table `messages_by_conversation`. |
| Kafka | 9092 | Decouples chat delivery from notifications and from other CORE-SERVICE instances. |
| Redis / Mailpit | 6379 / 1025 | Used by auth/notification; not used directly by CORE-SERVICE. |

---

## 3. Technology stack

| Concern | Choice | Notes |
|---|---|---|
| Base framework | Spring Boot 4.1.1, Java 21, Maven wrapper | `spring-boot-starter-parent`. |
| Service discovery | `spring-cloud-starter-netflix-eureka-client`, `@EnableDiscoveryClient` | Spring Cloud 2025.1.3 BOM. |
| REST | `spring-boot-starter-webmvc` | Servlet stack, `@RestController`, `ApiResponse<T>` envelope. |
| Validation | `spring-boot-starter-validation` | Jakarta Bean Validation on request DTOs. |
| Real-time | `spring-boot-starter-websocket` | Spring STOMP over WebSocket + SockJS, **in-memory** simple broker. |
| Relational persistence | `spring-boot-starter-data-jpa` + PostgreSQL driver | H2 driver for tests; `ddl-auto: update` in all non-test environments. |
| Wide-column persistence | `spring-boot-starter-data-cassandra` | Custom `AbstractCassandraConfiguration`; `SchemaAction.CREATE_IF_NOT_EXISTS`. |
| Messaging | `spring-kafka` (plain, **not** the Boot starter) | Producer and consumer factories are declared manually — Boot Kafka auto-configuration is intentionally absent. |
| Boilerplate | Lombok (`@Data`, `@Builder`, `@Slf4j`, `@RequiredArgsConstructor`) | Compile-time annotation processor configured in `pom.xml`. |
| Testing | `spring-boot-starter-webmvc-test`, `spring-kafka-test`, Mockito (via starter), H2 | Unit/slice tests only; no full context/integration suite. |
| No Spring Security | — | Identity is established by gateway header validation, not by a Spring Security filter chain. |

---

## 4. Deployment & runtime view

- **Single bootable JAR** built by `spring-boot-maven-plugin`, started via `CoreServiceApplication.main()` (`@SpringBootApplication`, `@EnableDiscoveryClient`).
- **Default port:** `${SERVER_PORT:8083}`.
- **Horizontal scaling:** multiple instances register with Eureka with unique instance IDs. The gateway load-balances REST with `lb://CORE-SERVICE`. WebSocket sessions are pinned to whichever instance handled the handshake; Kafka fan-out makes that safe.
- **No sticky sessions required:** a message produced by instance A is consumed by **every** instance (unique consumer group per instance) and pushed to that instance's local WebSocket clients.
- **Infrastructure bootstrap order:** Eureka → Gateway → Auth → Core → Notification; Cassandra needs ~30–45 s to become ready before CORE-SERVICE starts (keyspace is created at startup).
- **Configuration source:** `application.yml` with environment-variable overrides for every external dependency (DB, Cassandra, Kafka, Eureka, secret, WS origins). See §14.
- **Feature switches:** `CASSANDRA_ENABLED`, `KAFKA_ENABLED` — allow local/test runs with infrastructure disabled.

---

## 5. Layered / component architecture

```mermaid
flowchart TB
    subgraph L1["1 · Edge & security layer (trust boundary)"]
        F1["InternalGatewayFilter<br/>REST: verify secret → build UserPrincipal → ThreadLocal → clear"]
        F2["WebSocketHandshakeAuthInterceptor<br/>HTTP UPGRADE: verify secret + user headers → session attribute"]
        F3["StompConnectAuthInterceptor<br/>STOMP CONNECT: promote session user to Principal"]
        UC["UserContext (ThreadLocal) · UserPrincipal (implements Principal)"]
    end

    subgraph L2["2 · Presentation / API layer"]
        C1["ChatController<br/>REST: conversations, messages, read<br/>STOMP: /app/chat.send → /queue/message-sent"]
        C2["CoreTestController<br/>/api/core/test · /api/core/me"]
        EH["GlobalExceptionHandler (@RestControllerAdvice)<br/>400 / 403 / 500 mapping"]
        DTO["DTOs: ApiResponse, ConversationDto,<br/>ChatMessageDto, SendMessageRequest,<br/>StartConversationRequest"]
    end

    subgraph L3["3 · Domain / application service layer"]
        SVC["ChatService (@Transactional)<br/>conversation lifecycle · send · history · read receipt · idempotency · authorization"]
    end

    subgraph L4["4 · Integration / delivery layer"]
        PROD["ChatMessageProducer<br/>KafkaTemplate, key = conversationId, async + fallback"]
        FL1["ChatMessageFanoutListener<br/>chat-messages → local WebSocket"]
        FL2["MessageReadFanoutListener<br/>chat-read-receipts → local WebSocket"]
        BC["ChatMessageBroadcaster<br/>SimpMessagingTemplate · topic + per-user queue"]
    end

    subgraph L5["5 · Persistence layer"]
        RJP["ConversationRepository (JPA)<br/>ProcessedMessageRepository (JPA + native upsert)"]
        RC["ChatMessageCassandraRepository<br/>partition scan / composite-key lookup"]
    end

    subgraph L6["6 · Configuration / wiring"]
        CFG["CassandraConfig · JpaConfig · KafkaProducerConfig<br/>KafkaListenerConfig · WebSocketConfig"]
    end

    F1 --> C1 & C2
    F2 --> F3 --> C1
    F1 --> UC --> C1 & C2
    C1 --> DTO --> SVC
    C2 --> UC
    EH -.-> C1 & C2
    SVC --> RJP & RC
    SVC --> PROD
    SVC -.->|"Kafka-disabled fallback"| BC
    PROD -->|"Kafka topic"| FL1 & FL2
    FL1 & FL2 --> BC
    CFG -.-> L4 & L5
```

### Layer responsibilities

| Layer | Contains | Responsibility | Explicitly does **not** do |
|---|---|---|---|
| Edge & security | Filters/interceptors, `UserContext`, `UserPrincipal` | Establish a *trusted* identity from gateway headers; block direct access | JWT parsing, user lookup, role-based authorization |
| Presentation | Controllers, DTOs, exception advice | Protocol adaptation (HTTP/STOMP), validation, response envelope, error mapping | Business rules |
| Domain service | `ChatService` | All chat use cases, participant checks, idempotency, persistence orchestration, event publishing | Broker/client details |
| Integration | Producer, listeners, broadcaster | Kafka publish/subscribe, per-conversation ordering, local WebSocket push | Persistence |
| Persistence | JPA + Cassandra repositories | Data access, schema/query concerns | Business rules |
| Configuration | `@Configuration` classes | Bean wiring, conditional enablement, broker/broker-client setup | Runtime logic |

### Package map

```
com.ashutosh.core_service
├── CoreServiceApplication          # bootstrap + @EnableDiscoveryClient
├── config/                         # CassandraConfig, JpaConfig, KafkaProducerConfig,
│                                   # KafkaListenerConfig, WebSocketConfig
├── controller/                     # ChatController, CoreTestController, GlobalExceptionHandler
├── dto/                            # ApiResponse, ChatMessageDto, ConversationDto,
│                                   # SendMessageRequest, StartConversationRequest
├── entity/                         # Conversation, ProcessedMessage, ChatMessage (legacy), MessageStatus
│   └── cassandra/                  # ChatMessageCassandra, MessageKey
├── kafka/                          # ChatMessageEvent, MessageReadEvent, ChatMessageProducer,
│                                   # ChatMessageFanoutListener, MessageReadFanoutListener
├── repository/
│   ├── jpa/                        # ConversationRepository, ProcessedMessageRepository
│   └── cassandra/                  # ChatMessageCassandraRepository
├── security/                       # InternalGatewayFilter, WebSocketHandshakeAuthInterceptor,
│                                   # StompConnectAuthInterceptor, UserContext, UserPrincipal
├── service/                        # ChatService
└── websocket/                      # WebSocketConfig, ChatMessageBroadcaster
```

---

## 6. Data model & storage architecture

### 6.1 Polyglot persistence rationale

| Store | Holds | Why |
|---|---|---|
| **PostgreSQL** | `conversations`, `processed_messages` | Small, relational, transactional metadata; needs unique constraints, ordered listing, and **atomic idempotency claims** (`INSERT … ON CONFLICT DO NOTHING`). |
| **Apache Cassandra** | `messages_by_conversation` | Append-heavy, high-volume history; partition-per-conversation gives sequential reads and cheap writes; no joins/transactions needed. |

> **Note:** `entity/ChatMessage.java` maps a `chat_messages` table with indexes, but **no repository or code path uses it**. Message bodies live only in Cassandra; the JPA entity and `ChatMessageDto.fromEntity()` are legacy remnants. `MessageStatus.DELIVERED` is likewise defined but never set.

### 6.2 PostgreSQL schema (Hibernate `ddl-auto: update`)

**`conversations`**

| Column | Type | Notes |
|---|---|---|
| `id` | UUID (PK, generated) | Conversation identifier used as Kafka partition key. |
| `participant1_id`, `participant1_email` | varchar, NOT NULL | Lower-sorted user ID (see canonicalization below). |
| `participant2_id`, `participant2_email` | varchar, NOT NULL | Other participant. |
| `last_message_content` | varchar(1000) | Chat-list preview (message body itself limited to 4000). |
| `last_message_timestamp` | timestamp | Preview ordering. |
| `created_at` | timestamp, NOT NULL, immutable | `@PrePersist`. |
| `updated_at` | timestamp, NOT NULL | `@PreUpdate`; used to order conversation list. |

- Unique constraint `uk_conversation_participants (participant1_id, participant2_id)`.
- Indexes: `idx_conv_p1`, `idx_conv_p2`, `idx_conv_updated`.
- **Canonical ordering:** the smaller user ID string always becomes `participant1` (`user1Id.compareTo(user2Id) <= 0`), so `(A,B)` and `(B,A)` resolve to one row. `findBetweenUsers` queries both orientations.

**`processed_messages`** (idempotency ledger)

| Column | Notes |
|---|---|
| `id` UUID PK · `idempotency_key` varchar(200) **unique** · `message_id` · `conversation_id` |
| `sender_id`, `sender_email`, `recipient_id`, `recipient_email`, `content` varchar(4000), `status`, `sent_at`, `created_at` |

- Stores a **snapshot of the original response** so a retry returns the exact same DTO.
- `insertIfAbsent()` is a native `INSERT … ON CONFLICT (idempotency_key) DO NOTHING` returning an affected-row count (1 = won, 0 = lost race), avoiding an exception that would poison the JPA transaction.

### 6.3 Cassandra schema

**Keyspace:** `chat_core` (created at startup, `DURABLE_WRITES=true`, simple replication factor 1 — dev-oriented).

**Table:** `messages_by_conversation`

```sql
PRIMARY KEY ((conversation_id), sent_at, message_id)
WITH CLUSTERING ORDER BY (sent_at ASC, message_id ASC)
```

| Key part | Role |
|---|---|
| `conversation_id` — **partition key** | All messages of one conversation live in one partition → one sequential SSTable scan for history; distributes conversations across nodes. |
| `sent_at` — **clustering 1, ASC** | Physical chronological ordering on disk. |
| `message_id` — **clustering 2, ASC** | Guarantees uniqueness when two messages share the same timestamp. |

Non-key columns: `sender_id`, `sender_email`, `recipient_id`, `recipient_email`, `content`, `status` (SENT/READ as string), `read_at`.

Access patterns:
- `findByKeyConversationId(conversationId)` — derived query, sequential partition read (used by history endpoint).
- `findMessagesByConversation(conversationId)` — explicit `@Query ... ORDER BY sent_at ASC` (declared, currently unused).
- `findById(MessageKey)` — point read for read-receipt updates (needs conversationId + sentAt + messageId; hence the PATCH API requires `sentAt`).

---

## 7. External interfaces

### 7.1 REST API — all under `/api/core/**`, gateway-protected

| Method | Path | Purpose | Auth source | Response |
|---|---|---|---|---|
| `GET` | `/api/core/test` | Health/trust probe: proves JWT + gateway + user context reached the service | `UserContext` (ThreadLocal) | `ApiResponse<Map>` with service, port, user, status |
| `GET` | `/api/core/me` | Echo the authenticated principal | `UserContext` | `ApiResponse<UserPrincipal>` |
| `GET` | `/api/core/chat/conversations` | List conversations of current user, newest activity first | `UserContext` | `ApiResponse<List<ConversationDto>>` |
| `POST` | `/api/core/chat/conversations` | Start or retrieve a 1:1 conversation | `UserContext` + body `{recipientId, recipientEmail}` | `ApiResponse<ConversationDto>` |
| `GET` | `/api/core/chat/conversations/{id}/messages` | Full history from Cassandra, chronological | `UserContext` + participant check | `ApiResponse<List<ChatMessageDto>>` |
| `PATCH` | `/api/core/chat/conversations/{convId}/messages/{msgId}/read?sentAt={instant}` | Mark message READ (recipient only), publish receipt | `UserContext` | `ApiResponse<ChatMessageDto>` |

All responses use `ApiResponse<T> { success, message, data, timestamp }` with `data` omitted on errors.

### 7.2 WebSocket / STOMP interface

| Element | Value |
|---|---|
| Handshake endpoint | `/ws-chat` (native WebSocket **and** SockJS fallback); allowed origins from `websocket.allowed-origins` (default `*`) |
| App destination (inbound) | `/app/chat.send` → `ChatController.sendWebSocketMessage(@Payload SendMessageRequest, Principal)` |
| Sender confirmation | `@SendToUser("/queue/message-sent")` → client subscribes `/user/queue/message-sent` |
| Conversation broadcast | `/topic/conversations/{conversationId}` |
| Recipient personal queue | `convertAndSendToUser(recipientId, "/queue/messages", dto)` → `/user/queue/messages` |
| Read receipts | `/topic/conversations/{conversationId}/receipts` |
| Broker | In-memory `enableSimpleBroker("/topic", "/queue", "/user")`, app prefix `/app`, user prefix `/user` |

The STOMP `Principal` is **never** taken from client-supplied frame headers; it is promoted from the trusted handshake session attribute on CONNECT.

### 7.3 Kafka interface

| Topic | Producer | Consumers | Key | Payload |
|---|---|---|---|---|
| `chat-messages` | `ChatMessageProducer.publishMessageEvent` | (a) every CORE-SERVICE instance via unique fan-out group; (b) NOTIFICATION-SERVICE via `notification-service-group` | `conversationId` (fallback `senderId`) → per-conversation order | `ChatMessageEvent` (ids, emails, content, `sentAt`) |
| `chat-read-receipts` | `ChatMessageProducer.publishReadReceipt` | every CORE-SERVICE instance via unique fan-out group | `conversationId` (fallback `messageId`) | `MessageReadEvent` (message/conversation/sender/recipient, `readAt`) |

Consumers: `JsonDeserializer` with trusted package `com.ashutosh.core_service.kafka`; `auto-offset-reset: latest`.

### 7.4 Internal headers (gateway → core)

`X-Gateway-Internal-Secret`, `X-User-Id`, `X-User-Email`, `X-User-Role`. Any request without the exact secret is answered `403` with a JSON error, before reaching a controller.

---

## 8. Core flows

### 8.1 Start / retrieve a conversation

```mermaid
sequenceDiagram
    participant G as API Gateway
    participant F as InternalGatewayFilter
    participant C as ChatController
    participant S as ChatService
    participant DB as PostgreSQL

    G->>F: POST /api/core/chat/conversations + secret + user headers
    F->>F: verify secret, build UserPrincipal, UserContext.set
    F->>C: request
    C->>S: getOrCreateConversation(callerId, callerEmail, recipientId, recipientEmail)
    S->>S: reject self-conversation
    S->>DB: findBetweenUsers(A,B) (both orientations)
    alt exists
        DB-->>S: Conversation
    else missing
        S->>DB: save new Conversation with lexicographically sorted participants
    end
    S-->>C: Conversation
    C-->>G: ApiResponse<ConversationDto> (other participant resolved relative to caller)
    F->>F: UserContext.clear() in finally
```

### 8.2 Send a message (STOMP) — the primary flow

```mermaid
sequenceDiagram
    participant B as Sender browser
    participant WS as STOMP endpoint
    participant S as ChatService
    participant PG as PostgreSQL
    participant CASS as Cassandra
    participant K as Kafka
    participant L as Fanout listeners (all instances)
    participant R as Recipient browser(s)

    B->>WS: SEND /app/chat.send {conversationId?, recipientId, recipientEmail, content, idempotencyKey?}
    WS->>S: sendMessage(principal, request)
    S->>S: reject self-send
    opt idempotency key present
        S->>PG: findByIdempotencyKey(key)
        PG-->>S: prior? → return original DTO immediately (no write, no publish)
    end
    S->>PG: resolve conversation by id (verify participant) or getOrCreate
    opt idempotency key present
        S->>PG: INSERT ... ON CONFLICT DO NOTHING (atomic claim)
        PG-->>S: 0 = lost race → return winner's DTO
    end
    S->>CASS: save ChatMessageCassandra (PK = convId + now + new UUID)
    S->>PG: update conversation preview (last message, timestamp, updatedAt)
    opt kafkaEnabled
        S->>K: publish ChatMessageEvent (key = conversationId, async)
        K-->>L: delivered to EVERY CORE-SERVICE instance
        L->>R: /topic/conversations/{id} + /user/{recipientId}/queue/messages
    else kafka disabled / publish failed
        S->>R: local broadcaster only (same-instance clients)
    end
    S-->>WS: ChatMessageDto
    WS-->>B: MESSAGE /user/queue/message-sent (immediate confirmation)
```

Key properties:
- Storage writes happen **before** the Kafka publish; the STOMP reply is the sender's confirmation and does **not** wait for the broker round trip.
- The origin instance does **not** push directly on the success path — it receives its own event back through Kafka like every other instance.
- Kafka publish failures fall back to a local WebSocket push; a disconnected recipient still misses the message (no offline store-and-forward in this service).

### 8.3 Read message history

1. `GET /api/core/chat/conversations/{id}/messages`.
2. Load conversation from PostgreSQL; `hasParticipant(currentUserId)` else `SecurityException` → 403.
3. `findByKeyConversationId(id)` — Cassandra partition scan ordered by `sent_at ASC`.
4. Map each row to `ChatMessageDto` (string status parsed defensively; unknown → `SENT`).

### 8.4 Mark as read

1. `PATCH .../messages/{messageId}/read?sentAt=...` (both path/query parts are needed to reconstruct the composite key).
2. Point-read the message in Cassandra.
3. Verify `message.recipientId == currentUser.userId` → only the recipient may update.
4. Set `status=READ`, `readAt=now`, save (upsert on the same primary key).
5. Publish `MessageReadEvent` to `chat-read-receipts`; every instance broadcasts to `/topic/conversations/{id}/receipts`. When Kafka is off, broadcast locally.

---

## 9. Security architecture

### 9.1 Trust chain (defense in depth)

```mermaid
flowchart LR
    C["Client (browser controls<br/>JS headers/STOMP frames)"] -->|"JWT"| G["Gateway: strip 4 identity headers,<br/>validate JWT, inject verified headers + secret"]
    G -->|"REST"| R["InternalGatewayFilter:<br/>exact secret match → UserPrincipal in ThreadLocal"]
    G -->|"WS UPGRADE"| H["WebSocketHandshakeAuthInterceptor:<br/>secret + X-User-Id required → session attribute"]
    H --> ST["StompConnectAuthInterceptor on CONNECT:<br/>session attribute → STOMP Principal"]
    R & ST --> A["Controllers: read trusted principal only"]
    A --> Z["ChatService: participant / recipient checks"]
```

1. **Gateway strips spoofed headers** (`X-User-*`, `X-Gateway-Internal-Secret`) from the client request, validates the JWT, and injects verified values.
2. **REST filter** (`@Order(HIGHEST_PRECEDENCE)`, `OncePerRequestFilter`) rejects any request whose secret does not equal `gateway.internal-secret`; builds `UserPrincipal`, stores it in `UserContext` `ThreadLocal`, and **always clears it in `finally`**.
3. **WebSocket handshake interceptor** repeats the secret check and additionally requires a non-blank `X-User-Id`; stores a `UserPrincipal` in session attributes under `authenticatedUser`.
4. **STOMP CONNECT interceptor** reads only that session attribute and installs it as `Principal`; client-provided STOMP identity is ignored.
5. **Service-level authorization:** `hasParticipant()` on conversation reads, `hasParticipant()` on send, recipient-only check on read receipts; self-conversation/self-send rejected.
6. **Error mapping:** `SecurityException` → 403, `IllegalArgumentException` / validation failures → 400, anything else → 500 (all wrapped in `ApiResponse.error`).

### 9.2 Security characteristics & gaps

| Aspect | Current state | Assessment |
|---|---|---|
| Direct access | Blocked by shared secret on REST and WS handshake | Effective, but a **static shared secret** compared with plain `String.equals` (not constant-time) and shipped with a default in source/YAML; rotate via `GATEWAY_INTERNAL_SECRET` in production. |
| Identity | From gateway headers only; role forwarded but never used for authorization | Correct trust model; no RBAC in core. |
| Transport | No TLS inside the service; WS origins default `*` | Terminate TLS at Nginx/gateway and set `WEBSOCKET_ALLOWED_ORIGINS` to explicit origins in production. |
| WS subscriptions | Simple broker has no subscription ACL; any authenticated socket may subscribe to `/topic/conversations/{anyId}` and receive broadcasts | **Gap** — add a `ChannelInterceptor` on SUBSCRIBE that checks conversation participation. |
| Idempotency keys | Unique globally, not scoped per sender | A client could collide with another user's key and receive their message snapshot; scope by sender or namespace the key. |
| Audit / rate limits | Debug/warn logs only; no per-user rate limiting | Gateway-level limits recommended. |

---

## 10. Eventing & cross-instance delivery design

**Problem:** the STOMP broker is an in-memory component of one JVM. If Alice is connected to instance 1 and Bob to instance 2, a push from instance 1 would never reach Bob.

**Solution — Kafka fan-out:**

- Each CORE-SERVICE instance creates two `@KafkaListener`s with `groupId = "<prefix>-" + UUID.randomUUID()`. The random suffix means **each instance gets its own consumer group**, so every instance receives **every** event (broadcast semantics, not competing consumers).
- Each listener converts the event to `ChatMessageDto` and calls `ChatMessageBroadcaster`, which pushes to the local broker → only its own attached clients.
- NOTIFICATION-SERVICE uses a **stable** group (`notification-service-group`), so within that service events are distributed (competing consumers), while all instances of it collectively see each event once.
- Partition key = `conversationId`, giving **per-conversation ordering** and co-locating a conversation's events.
- Publishing is asynchronous (`CompletableFuture`); on exception or failed future the producer falls back to a local broadcast so the feature is never completely dead.
- `KAFKA_ENABLED=false` suppresses publishing and switches `ChatService` to local broadcast only; note the listeners are still registered and will try to connect to the broker.

**Semantics to be aware of:**

- At-least-once delivery → duplicate events possible; clients should tolerate duplicate DTOs.
- `auto-offset-reset: latest` + per-startup group IDs means a restarted instance does **not** replay old messages to newly connected clients — history comes from the REST/Cassandra read path instead.
- No transactional outbox: the Cassandra/PostgreSQL writes and the Kafka publish are not atomically coupled. A crash between them can leave a stored message that was never published (recipients get it on next history fetch, but no real-time push/email).

---

## 11. WebSocket design details

- `WebSocketConfig` enables `@EnableWebSocketMessageBroker`, registers `/ws-chat` twice (native + SockJS) with the handshake interceptor and configurable origin patterns.
- Inbound channel is guarded by `StompConnectAuthInterceptor`; only CONNECT is inspected, other frames pass through.
- `SimpMessagingTemplate` destinations:
  - `convertAndSend("/topic/conversations/{id}", dto)` — everyone viewing the conversation on that instance.
  - `convertAndSendToUser(recipientId, "/queue/messages", dto)` — resolved against the STOMP `Principal.getName()`, which `UserPrincipal` implements as **userId** (fallback email) for exactly this routing.
  - `convertAndSend("/topic/conversations/{id}/receipts", dto)` — read receipts.
  - `@SendToUser("/queue/message-sent")` — immediate sender acknowledgement.
- Broadcasting is wrapped in try/catch: a disconnected client never breaks message sending.
- Because there is no external broker (Redis/Kafka-backed STOMP), broker state is local; multi-instance correctness is delegated to the Kafka fan-out described above.

---

## 12. Idempotency & consistency model

| Mechanism | Implementation | Effect |
|---|---|---|
| Fast-path duplicate detection | `findByIdempotencyKey` before any write | Retries return the original snapshot DTO; no duplicate message, no duplicate Kafka event. |
| Atomic claim | Native `INSERT … ON CONFLICT DO NOTHING` inside `@Transactional` | Two simultaneous retries cannot both persist; loser re-reads and returns the winner's DTO. |
| Rollback safety | Reservation is written in the same JPA transaction | A later failure removes the reservation — no orphaned keys blocking future retries. |
| Ordering | Kafka key = conversation id; Cassandra clustering = `sent_at ASC` | Per-conversation chronological delivery and storage. |
| Authorization consistency | Conversation lookup + `hasParticipant` before writes | Non-participants cannot inject messages or read history. |
| Known inconsistency | `ConversationDto.unreadCount` is always populated as `0` | Unread badges are not implemented; would need a per-user read-offset/counter query. |
| Known inconsistency | No DB↔Kafka atomicity | Dual-write gap (see §10). |

---

## 13. Configuration reference

| Setting (env override) | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8083` | HTTP/WS port |
| `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` | `jdbc:postgresql://localhost:5432/core_service_chat` / `postgres` / … | PostgreSQL connection |
| `spring.jpa.hibernate.ddl-auto` | `update` | Schema generation (tests use `create-drop` on H2) |
| `CASSANDRA_ENABLED` | `true` | Enables `CassandraConfig` + repositories |
| `CASSANDRA_KEYSPACE/CONTACT_POINTS/PORT/LOCAL_DATACENTER` | `chat_core` / `localhost` / `9042` / `datacenter1` | Cassandra topology |
| `CASSANDRA_USERNAME/PASSWORD` | empty | Optional driver auth credentials (`SessionBuilderConfigurer`) |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Broker |
| `KAFKA_ENABLED` | `true` | Publish vs. local-WebSocket fallback |
| `KAFKA_TOPIC_CHAT_MESSAGES` | `chat-messages` | Message topic |
| `KAFKA_TOPIC_READ_RECEIPTS` | `chat-read-receipts` | Receipt topic |
| `GATEWAY_INTERNAL_SECRET` | default in YAML | Shared secret with gateway (must match on both sides) |
| `WEBSOCKET_ALLOWED_ORIGINS` | `*` | CORS for WS handshake |
| Eureka `defaultZone` | `http://localhost:8761/eureka/` | Registry |

**Configuration caveats**
- The project depends on plain `spring-kafka`, so Boot's Kafka auto-configuration is absent: `KafkaProducerConfig` and `KafkaListenerConfig` hand-build factories. YAML keys under `spring.kafka.*` that are not re-declared in those classes (e.g. `spring.json.add.type.headers`) do not affect the manual factories; type headers are therefore sent and consumers rely on trusted packages/default types instead.
- Two JSON deserializer factories exist because message events and read receipts have different payload types.
- Secrets and defaults live in `application.yml`; externalize all of them in real deployments.

---

## 14. Resilience & failure modes

| Failure | Behaviour | Mitigation in place |
|---|---|---|
| Direct call without gateway secret | 403 JSON error before controller | `InternalGatewayFilter`, WS handshake interceptor |
| Invalid/missing JWT | Rejected at gateway (401), never reaches core | Gateway filter + 3 retries/CB upstream |
| Kafka broker down | `send()` future fails or throws → local WebSocket broadcast only; offline users get no push/email; messages still stored | Producer fallback + local broadcast; history read still works |
| Cassandra down | Message save/history/read fails → 500 via global handler | No retry/circuit breaker inside core (gateway CB helps) |
| PostgreSQL down | Conversation/idempotency operations fail → 500 | Gateway CB/retry |
| Concurrent conversation creation | Unique constraint may reject one race | Not fully handled (see gaps) |
| Duplicate client retry | Original DTO returned | Idempotency ledger + atomic upsert |
| Disconnected WebSocket client | Broadcast exception logged and swallowed | try/catch in `ChatMessageBroadcaster` |
| Non-participant access | 403 `SecurityException` | Service-level checks |
| Two messages same `sentAt` | Composite key includes `messageId` | Uniqueness preserved |

**Not present:** actuator/health endpoints, metrics, distributed tracing, DLQ, retry templates with backoff on listeners, transactional outbox, pagination, group chat, presence/typing indicators, `DELIVERED` status transitions.

---

## 15. Observability

- Lombok `@Slf4j` in all major classes; logs are prefixed by component (`[CORE-SERVICE]`, `[ChatService]`, `[CORE-SERVICE Kafka]`, `[CORE-SERVICE WS]`) with message IDs, conversation IDs, sender/recipient emails.
- Levels: application `DEBUG`, Kafka `INFO`, Eureka discovery `INFO`.
- `CoreTestController` logs the authenticated user on `/api/core/test`.
- **Gaps:** no structured JSON logging, no correlation/request IDs, no Micrometer/Prometheus, no actuator health, no tracing. Adding a request-ID filter propagated into Kafka headers would be the first step.

---

## 16. Testing strategy

| Test class | Style | What it verifies |
|---|---|---|
| `ChatServiceTest` | Mockito unit tests + `ReflectionTestUtils` for `kafkaEnabled` | Send (Cassandra save + Kafka publish, no direct broadcast), self-send rejection, history read, non-participant 403, read receipt, Kafka-disabled local fallback, idempotent retry, idempotency race loser, atomic key reservation. |
| `ChatControllerTest` | Standalone MockMvc + real `InternalGatewayFilter` + `GlobalExceptionHandler` | Direct access 403, gateway-authenticated 200, conversation DTO mapping, STOMP handler returns DTO. |
| `CoreTestControllerTest` | Standalone MockMvc + filter | Missing/invalid secret 403, valid headers 200, `/me` principal echo. |
| `src/test/resources/application.yml` | H2 in PostgreSQL mode, `ddl-auto: create-drop`, Cassandra auto-config excluded, `kafka.enabled: false`, Eureka disabled | Allows slice tests without infrastructure. |

**Coverage gaps:** no integration test with real Kafka/Cassandra, no WebSocket end-to-end test, no test for listeners/broadcaster, no concurrency test for the idempotency upsert or conversation creation race.

---

## 17. Scalability considerations

- **REST:** stateless; scale by adding instances registered in Eureka.
- **WebSocket:** each instance holds its own sessions; scale horizontally, relying on Kafka fan-out. Memory per instance grows with open sockets; an external STOMP relay would be needed for very high connection counts.
- **Cassandra:** one partition per conversation gives efficient history scans; very large/long-lived conversations become wide partitions — consider time-bucketed partition keys or capped/paginated reads in future.
- **History API:** returns **all** messages in one response — unbounded payload; add pagination/keyset queries (`sent_at` cursor) for production.
- **Kafka:** 3 partitions in the local broker; key = conversation id → ordering per conversation; more partitions increase throughput but preserve order only within a partition.
- **PostgreSQL:** idempotency ledger grows indefinitely; add retention/TTL policy.

---

## 18. Design decisions & trade-offs

| Decision | Rationale | Trade-off |
|---|---|---|
| Gateway-validated headers instead of JWT inside core | Single auth boundary; core stays simple and dependency-light | Security rests entirely on the shared secret and gateway correctness |
| PostgreSQL for metadata, Cassandra for messages | Transactions/uniqueness where needed; cheap append and ordered reads for history | Dual-write consistency problem; two databases to operate |
| Unique consumer group per core instance | Cross-instance WebSocket delivery without sticky sessions or external broker | Every instance processes every event; CPU/bandwidth scale with instance count |
| Kafka key = conversation id | Preserve per-conversation order | Hot conversations concentrate on one partition |
| Async publish + local fallback | Sender confirmation is fast; feature degrades gracefully | Recipients on other instances may miss an event if publishing fails |
| Idempotency ledger with atomic upsert | Safe retries under network failures | Extra write on every send and unbounded table growth |
| In-memory STOMP broker | Zero extra infrastructure for local dev | Local-only state; solved at app level with Kafka fan-out, but no built-in subscription ACL |
| Plain `spring-kafka`, manual factories | Explicit control over serializers and fan-out groups | Duplicates configuration and bypasses Boot defaults |

---

## 19. Known gaps & recommended evolution (prioritized)

1. **Transactional outbox / CDC** for message writes + Kafka publish to remove the dual-write gap (e.g. Debezium or an outbox table poller).
2. **WebSocket SUBSCRIBE authorization** — reject subscriptions to conversations the principal is not part of.
3. **Pagination for history** and conversation-list unread counts (currently hardcoded `0`).
4. **Secret hygiene** — remove default secrets from YAML, use a secret manager, constant-time comparison, rotation support.
5. **TLS + restricted WS origins**; explicit `WEBSOCKET_ALLOWED_ORIGINS` in production.
6. **Paginated/TTL'd idempotency ledger** and sender-scoped idempotency keys.
7. **Handle concurrent conversation creation** (DB-level `ON CONFLICT DO RETURNING` / retry) instead of relying on unique constraint alone.
8. **Observability** — actuator health, correlation IDs propagated through REST → Kafka → WS, metrics and alerting.
9. **Delivery lifecycle** — actually use `DELIVERED`, add per-user read offsets, dead-letter topic and listener retry/backoff.
10. **Production Cassandra** — replication factor > 1, `SchemaAction` migration strategy, compaction tuning, partition-width monitoring.
11. **Remove legacy code** — unused `ChatMessage` JPA entity and unused repository method, or intentionally repurpose them.
12. **Group chat / presence** — the roadmap item mentioned by `/api/core/test` response.

---

## 20. Quick file-to-concern reference

| Concern | File(s) |
|---|---|
| Bootstrap / discovery | `CoreServiceApplication.java` |
| REST + STOMP endpoints | `controller/ChatController.java`, `controller/CoreTestController.java` |
| Error envelope | `controller/GlobalExceptionHandler.java`, `dto/ApiResponse.java` |
| Business logic | `service/ChatService.java` |
| Conversation / idempotency persistence | `repository/jpa/*`, `entity/Conversation.java`, `entity/ProcessedMessage.java` |
| Message history persistence | `repository/cassandra/ChatMessageCassandraRepository.java`, `entity/cassandra/*` |
| Events & fan-out | `kafka/*` |
| Real-time push | `websocket/WebSocketConfig.java`, `websocket/ChatMessageBroadcaster.java` |
| Security | `security/*` |
| Wiring | `config/*`, `resources/application.yml` |
| Tests | `src/test/**` |

---

*Document generated from the repository source on 2026-12-09. Where behaviour and comments differ, the code paths described in §8 are authoritative.*
