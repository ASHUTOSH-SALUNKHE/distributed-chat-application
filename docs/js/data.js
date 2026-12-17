/* ============================================================================
   Source-Verified Architecture Dataset
   Every service, class, endpoint, schema, key, metric, and snippet below is
   derived directly from the backend source code of this repository.
   ============================================================================ */

window.CHAT_DOCS = {
  repo: {
    name: "Distributed Real-Time Chat Application",
    githubUrl: "https://github.com/ASHUTOSH-SALUNKHE/distributed-chat-application",
    owner: "ASHUTOSH-SALUNKHE",
    branch: "main",
    javaVersion: "21",
    springBootVersion: "4.1.1",
    springCloudVersion: "2025.1.3",
    license: "MIT",
  },

  metrics: [
    { value: "5", label: "Microservices", detail: "Spring Boot 4.1.1 · Java 21" },
    { value: "179", label: "Automated Tests", detail: "30 test classes · 0 failures" },
    { value: "23", label: "Business REST APIs", detail: "+ 20 Actuator endpoints" },
    { value: "4", label: "Core Data Engines", detail: "PG · Cassandra · Redis · Kafka" },
    { value: "5", label: "Observability Tools", detail: "Prom · Grafana · Tempo · Loki · OTel" },
  ],

  techStack: [
    { code: "J21", name: "Java 21", meta: "Virtual Threads", color: "#fb923c" },
    { code: "SB4", name: "Spring Boot", meta: "4.1.1", color: "#34d399" },
    { code: "SC", name: "Spring Cloud", meta: "2025.1.3 · Gateway/Eureka", color: "#60a5fa" },
    { code: "SS", name: "Spring Security", meta: "JWT + BCrypt + Basic", color: "#38bdf8" },
    { code: "WS", name: "STOMP / SockJS", meta: "Spring WebSocket", color: "#a78bfa" },
    { code: "KF", name: "Apache Kafka", meta: "3.7.0 KRaft · 3p", color: "#c084fc" },
    { code: "RD", name: "Redis", meta: "7.4 · Lua Scripts", color: "#fb7185" },
    { code: "CS", name: "Cassandra", meta: "4.1.8 · Wide-Column", color: "#2dd4bf" },
    { code: "PG", name: "PostgreSQL", meta: "16.8 · Flyway", color: "#60a5fa" },
    { code: "R4J", name: "Resilience4j", meta: "CB · TimeLimiter · Retry", color: "#fbbf24" },
    { code: "NX", name: "Nginx", meta: "1.27 Reverse Proxy", color: "#34d399" },
    { code: "OT", name: "OpenTelemetry", meta: "Traces · Logs · Metrics", color: "#38bdf8" },
    { code: "PR", name: "Prometheus", meta: "3.2.1 · 6 Alert Rules", color: "#f97316" },
    { code: "GF", name: "Grafana", meta: "11.5.2 · 2 Dashboards", color: "#fbbf24" },
    { code: "TP", name: "Tempo & Loki", meta: "2.7.1 · 3.4.2", color: "#818cf8" },
    { code: "DK", name: "Docker Compose", meta: "Infra + --profile apps", color: "#38bdf8" },
  ],

  microservices: [
    {
      id: "eureka-service",
      name: "EUREKA-SERVICE",
      shortName: "Eureka",
      port: 8761,
      color: "#818cf8",
      role: "Service Discovery & Registry",
      summary: "Central Netflix Eureka server allowing dynamic lookup and load balancing (lb:// and lb:ws://) across microservices without hardcoded downstream URLs.",
      database: "None (in-memory registry)",
      protocols: ["HTTP", "Eureka REST", "HTTP Basic Auth", "Prometheus"],
      technologies: ["Spring Cloud Netflix Eureka Server", "Spring Security", "Actuator", "OpenTelemetry"],
      responsibilities: [
        "Maintains live service instances and heartbeats (30s renewal / 90s eviction)",
        "Protects registry & dashboard with HTTP Basic Auth",
        "Disables CSRF only for /eureka/** registration callbacks",
        "Exposes /actuator/health, /info, and /prometheus unauthenticated for probes/scraping",
      ],
      overview: {
        what: "Runs the centralized Netflix Eureka service registry on port 8761 where API-GATEWAY-SERVICE, AUTH-SERVICE, CORE-SERVICE, and NOTIFICATION-SERVICE register themselves on startup.",
        why: "Decouples service discovery from static IP/port configuration so horizontally scaled instances of CORE-SERVICE or AUTH-SERVICE can join and leave the cluster dynamically.",
        ownership: "Owns runtime service instance topology, heartbeat liveness tracking, and eviction intervals (eviction-interval-timer-in-ms: 15000, response-cache-update-interval-ms: 3000).",
        separation: "Isolating discovery keeps registration lightweight and independent of request routing or business logic.",
      },
      architecture: {
        basePackage: "com.ashutosh.eureka_service",
        layers: [
          { layer: "Bootstrap", classes: ["EurekaServiceApplication (@EnableEurekaServer)"] },
          { layer: "Security Config", classes: ["config.SecurityConfig (SecurityFilterChain, HTTP Basic, CSRF ignored on /eureka/**)"] },
          { layer: "Observability", classes: ["Actuator probes (/actuator/health/liveness, /readiness)", "Prometheus scrape endpoint", "OTLP trace/log export"] },
        ],
      },
      flowScenario: "service-discovery",
      communication: [
        { type: "Eureka REST", direction: "Inbound", detail: "All 4 other services register and fetch registry every 5s (registry-fetch-interval-seconds: 5)." },
        { type: "Observability", direction: "Outbound / Scraped", detail: "Prometheus scrapes /actuator/prometheus every 15s; OTel Collector receives traces/logs at :4318." },
      ],
      codeExcerpt: {
        file: "EUREKA-SERVICE/src/main/java/com/ashutosh/eureka_service/config/SecurityConfig.java",
        lang: "java",
        code: `@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers("/eureka/**"))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/prometheus",
                                "/actuator/info"
                        ).permitAll()
                        .anyRequest().authenticated()
                )
                .httpBasic(Customizer.withDefaults());
        return http.build();
    }
}`,
      },
      failureHandling: [
        "Self-preservation is configurable via EUREKA_SELF_PRESERVATION (default false in dev so crashed instances evict quickly within 15s timer).",
        "If Eureka goes temporarily down, clients continue routing using their cached registry snapshot until leases expire.",
        "Single-node topology in this repository: multi-node peer-aware Eureka replication is a future production enhancement.",
      ],
      testing: {
        testCount: 4,
        classes: ["EurekaServiceApplicationTests (context load, Actuator health, Basic Auth enforcement on /eureka/apps and dashboard)"],
        cmdWin: "cd EUREKA-SERVICE; .\\mvnw.cmd test",
        cmdUnix: "cd EUREKA-SERVICE && ./mvnw test",
      },
    },
    {
      id: "api-gateway-service",
      name: "API-GATEWAY-SERVICE",
      shortName: "API Gateway",
      port: 7070,
      color: "#38bdf8",
      role: "Reactive Edge Gateway & Trust Boundary",
      summary: "Single public Spring Cloud Gateway (WebFlux) entrypoint enforcing path safety, header sanitization, JWT validation, fail-closed Redis revocation checks, rate limiting, and Resilience4j circuit breaking.",
      database: "Redis 7.4 (reactive blacklist & rate limits)",
      protocols: ["HTTP/1.1", "WebSocket (lb:ws://)", "Reactive Redis", "Eureka", "Prometheus"],
      technologies: ["Spring Cloud Gateway WebFlux", "Resilience4j Reactor", "Reactive Redis", "JJWT 0.12.5", "Micrometer"],
      responsibilities: [
        "Rejects suspicious/path-traversal raw paths (.., ;, //, \\, %2e, %2f, %5c, %00) with 400",
        "Strips 6 spoofable headers and propagates validated X-Correlation-Id",
        "Validates JWT contract (iss, aud, token_type, jti, sub, UUID userId, role) and Redis blacklist",
        "Injects X-Gateway-Internal-Secret and verified user headers; strips access_token on WS upgrade",
        "Enforces Redis RequestRateLimiter, CircuitBreaker, GET-only Retry, and TimeLimiter per route",
      ],
      overview: {
        what: "Non-blocking reactive edge gateway built on Spring Cloud Gateway Server WebFlux + Netty, routing REST (/api/auth/**, /api/users/**, /api/core/**, /api/notifications/**) and WebSocket/SockJS (/ws-chat, /ws-chat-sockjs/**).",
        why: "Centralizes authentication, revocation, rate limiting, CORS, and fault isolation in one hardened perimeter so downstream business services stay focused and block direct access.",
        ownership: "Owns external routing, edge CORS, fail-closed unknown-path 404s, circuit breaker fallback responses (/fallback/*), and gateway.auth.* Micrometer counters.",
        separation: "Uses Reactive Netty + ReactiveStringRedisTemplate to handle thousands of concurrent REST and WebSocket upgrade requests without blocking servlet threads.",
      },
      architecture: {
        basePackage: "com.ashutosh.api_gateway",
        layers: [
          { layer: "Bootstrap", classes: ["ApiGatewayServiceApplication"] },
          { layer: "Security Filters", classes: ["security.GatewayAuthFilter (GlobalFilter + WebFilter, order HIGHEST_PRECEDENCE+10)", "security.JwtValidator", "security.TokenBlacklistService"] },
          { layer: "Resilience & Routing", classes: ["config.RateLimiterConfig (userOrIpKeyResolver)", "application.yml routes: CORE-SERVICE-WS, AUTH-SERVICE, CORE-SERVICE, NOTIFICATION-SERVICE"] },
          { layer: "Controllers", classes: ["controller.GatewayController (GET /api/gateway)", "controller.FallbackController (/fallback/auth|core|notifications — internal forward only)"] },
        ],
      },
      flowScenario: "message-send",
      communication: [
        { type: "REST / WS", direction: "Inbound", detail: "Accepts client requests directly (:7070) or proxied via Nginx (:8088)." },
        { type: "Reactive Redis", direction: "Outbound", detail: "Checks blacklist:jti:{jti} and revoked:user:{userId}; enforces token-bucket RequestRateLimiter." },
        { type: "Load-Balanced HTTP/WS", direction: "Outbound", detail: "Routes via Eureka to lb://AUTH-SERVICE, lb://CORE-SERVICE, lb://NOTIFICATION-SERVICE, and lb:ws://CORE-SERVICE (no CB/Retry on WS)." },
      ],
      codeExcerpt: {
        file: "API-GATEWAY-SERVICE/src/main/java/com/ashutosh/api_gateway/security/GatewayAuthFilter.java",
        lang: "java",
        code: `private ServerHttpRequest buildAuthenticatedRequest(ServerHttpRequest sanitizedRequest,
                                                    JwtValidator.ValidationResult result,
                                                    String correlationId,
                                                    boolean wsPath) {
    ServerHttpRequest.Builder builder = sanitizedRequest.mutate()
            .headers(headers -> {
                HEADERS_TO_STRIP.forEach(headers::remove);
                headers.set(HEADER_INTERNAL_SECRET, gatewayInternalSecret);
                headers.set(HEADER_USER_ID, result.getUserId());
                headers.set(HEADER_USER_EMAIL, result.getEmail());
                headers.set(HEADER_USER_ROLE, result.getRole());
                headers.set(HEADER_CORRELATION_ID, correlationId);
            });

    if (wsPath && sanitizedRequest.getQueryParams().containsKey(ACCESS_TOKEN_QUERY_PARAM)) {
        builder.uri(stripAccessTokenQueryParam(sanitizedRequest));
    }

    return builder.build();
}`,
      },
      failureHandling: [
        "TokenBlacklistService defaults to fail-closed (SECURITY_BLACKLIST_FAIL_CLOSED=true): Redis errors reject protected requests with 401 rather than allowing revoked tokens through.",
        "Resilience4j circuit breakers (sliding window 10, min 5 calls, 50% threshold, 10s open, 3 half-open calls) forward to sanitized 503 JSON responses in FallbackController.",
        "TimeLimiters: 8s for AUTH-SERVICE (BCrypt/SMTP overhead), 5s for CORE-SERVICE and NOTIFICATION-SERVICE. Retries apply ONLY to GET 5xx errors (2 retries, 50ms→250ms exponential backoff).",
        "WebSocket route CORE-SERVICE-WS intentionally omits CircuitBreaker and Retry to avoid breaking long-lived upgrades.",
      ],
      testing: {
        testCount: 39,
        classes: [
          "ApiGatewayServiceApplicationTests (context & route tests)",
          "GatewayAuthFilterTest (12 tests — path traversal, header stripping, fail-closed 404, WS query strip, idempotent dual filter)",
          "JwtValidatorTest (13 tests — signature, expiry, issuer, audience, token_type, jti, UUID userId, role)",
          "TokenBlacklistServiceTest (7 tests — JTI blacklist, revocation timestamp, fail-closed vs fail-open)",
        ],
        cmdWin: "cd API-GATEWAY-SERVICE; .\\mvnw.cmd test",
        cmdUnix: "cd API-GATEWAY-SERVICE && ./mvnw test",
      },
    },
    {
      id: "auth-service",
      name: "AUTH-SERVICE",
      shortName: "Auth",
      port: 8082,
      color: "#60a5fa",
      role: "Identity, OTP, JWT & User Directory",
      summary: "Manages Cloudflare Turnstile verification, HMAC-SHA256 salted OTP flows, BCrypt user accounts, JWT issuance, rotated HTTP-only refresh sessions with reuse detection, and user lookup/search.",
      database: "PostgreSQL (auth_service_chat) + Redis 7.4",
      protocols: ["REST (HTTP)", "JDBC / Flyway", "Redis (Lua)", "SMTP / Resend API", "Eureka"],
      technologies: ["Spring Security", "Spring Data JPA", "Flyway", "MapStruct 1.5.5", "JJWT 0.12.5", "Redis Lua Scripts", "JavaMail / Resend"],
      responsibilities: [
        "Verifies Cloudflare Turnstile tokens and issues single-use Redis registration tokens",
        "Registers and resets passwords using salted HMAC-SHA256 OTPs with atomic Lua attempt/resend limits",
        "Issues HS256 access tokens (600s) and rotating refresh cookies (7d idle / 30d absolute)",
        "Detects refresh-token reuse via ROTATED:<sessionId> markers and evicts all user sessions",
        "Exposes /api/users/me, /lookup?email=, and wildcard-escaped /search?q= endpoints",
      ],
      overview: {
        what: "Stateless Spring Security identity microservice owning user credentials, email verification, password reset, session lifecycle, token revocation, and user directory queries.",
        why: "Isolating cryptography, BCrypt hashing, OTP secrets, refresh cookie rotation, and CAPTCHA verification prevents credential logic from leaking into chat messaging code.",
        ownership: "Owns PostgreSQL auth_service_chat (users table, Flyway V1–V3), Redis keys for sessions/refresh/OTP/pending flows/token blacklists/Lua rate buckets, and auth.* Micrometer counters.",
        separation: "CORE-SERVICE never parses JWTs or queries users; it relies exclusively on Gateway-verified identity headers.",
      },
      architecture: {
        basePackage: "com.ashutosh.auth_service",
        layers: [
          { layer: "Controllers", classes: ["authentication.controller.AuthController (10 endpoints)", "authentication.controller.UserController (3 endpoints)"] },
          { layer: "Filters & Rate Limit", classes: ["Filter.LoggingFilter", "Filter.JwtAuthenticationFilter", "RateLimit.RateLimitInterceptor (@RateLimit Lua token bucket)"] },
          { layer: "Services", classes: ["service.auth.AuthService", "service.auth.CustomUserDetailsService", "service.auth.HelperMethods", "service.jwt.JwtService", "service.jwt.TokenService", "service.otp.OtpService", "service.captcha.CaptchaService", "service.captcha.TurnstileCaptchaService", "service.emailSender.SmtpEmailSender / ResendEmailSender"] },
          { layer: "Persistence & Mapping", classes: ["entity.User", "repository.UserRepository", "Mapper.UserMapper (MapStruct)", "Flyway V1..V3"] },
          { layer: "Config & Utils", classes: ["config.SecurityConfig", "config.JwtConfig", "config.WebConfig", "util.ClientIpResolver", "util.HashUtil", "exception.GlobalExceptionHandler"] },
        ],
      },
      flowScenario: "auth-flow",
      communication: [
        { type: "REST", direction: "Inbound", detail: "Public /api/auth/** and JWT-protected /api/users/** routed via API-GATEWAY-SERVICE." },
        { type: "PostgreSQL", direction: "Outbound", detail: "auth_service_chat (users table with unique lowercase email index uk_users_email_lower)." },
        { type: "Redis", direction: "Outbound", detail: "Pipelined sessions, ROTATED: markers, blacklist:jti:*, revoked:user:*, OTP Lua scripts, pending flows, token-bucket rate limits." },
        { type: "HTTPS / SMTP", direction: "Outbound", detail: "Cloudflare Turnstile siteverify API (2s connect / 3s read timeout) + Mailpit SMTP or Resend HTTPS API." },
      ],
      codeExcerpt: {
        file: "AUTH-SERVICE/src/main/java/com/ashutosh/auth_service/authentication/service/jwt/TokenService.java",
        lang: "java",
        code: `if (mappedValue.startsWith(ROTATED_PREFIX)) {
    String rotatedSessionId = mappedValue.substring(ROTATED_PREFIX.length());
    UUID compromisedUserId = resolveUserIdForReuse(rotatedSessionId, tokenEmail);
    if (compromisedUserId != null) {
        evictUserSessions(compromisedUserId);
        revokeAllUserAccessTokens(compromisedUserId);
    }
    stringRedisTemplate.delete(refreshLookupKey);
    log.warn("Refresh token reuse detected for rotated session={} userId={}", rotatedSessionId, compromisedUserId);
    throw new SecurityException("Token reuse detected");
}`,
      },
      failureHandling: [
        "Dummy Cloudflare Turnstile secret (1x000...AA) throws IllegalStateException at startup if active profile includes prod.",
        "SMTP send failure rolls back OTP Redis keys and decrements the resend counter so users are not locked out.",
        "Pending registration/reset Redis keys are deleted in TransactionSynchronization.afterCommit() to prevent deleting state if DB commit fails.",
        "Note: RateLimitInterceptor fails open (logs error and allows request) if Redis throws during rate-limit check, prioritizing availability on auth endpoints.",
      ],
      testing: {
        testCount: 56,
        classes: [
          "AuthServiceApplicationTests (1)",
          "AuthControllerTest",
          "UserControllerTest",
          "RateLimitInterceptorTest",
          "UserRepositoryTest (H2 PostgreSQL mode + Flyway db/h2 migrations)",
          "AuthServiceTest",
          "CustomUserDetailsServiceTest",
          "TurnstileCaptchaServiceTest",
          "EmailSenderTest",
          "JwtServiceTest",
          "TokenServiceTest",
          "OtpServiceTest",
        ],
        cmdWin: "cd AUTH-SERVICE; .\\mvnw.cmd test",
        cmdUnix: "cd AUTH-SERVICE && ./mvnw test",
      },
    },
    {
      id: "core-service",
      name: "CORE-SERVICE",
      shortName: "Core Chat",
      port: 8083,
      color: "#34d399",
      role: "Chat Engine, STOMP Broker, Polyglot Storage & Kafka Fan-out",
      summary: "Owns 1:1 conversations and sender-scoped idempotency in PostgreSQL, chronological message history in Cassandra, real-time STOMP delivery with SUBSCRIBE ACLs, and cross-instance Kafka fan-out.",
      database: "PostgreSQL (core_service_chat) + Cassandra (chat_core)",
      protocols: ["REST (HTTP)", "WebSocket / STOMP", "SockJS", "Kafka", "JDBC / Flyway", "CQL"],
      technologies: ["Spring WebMVC", "Spring WebSocket STOMP", "Spring Data JPA + Flyway", "Spring Data Cassandra", "Spring Kafka 4.1.1", "Virtual Threads", "Micrometer"],
      responsibilities: [
        "Manages canonical 1:1 conversations, optimistic locking (version), and per-participant unread counts",
        "Stores append-heavy messages in Cassandra messages_by_conversation with cursor pagination (limit 1–200, before)",
        "Claims (sender_id, idempotency_key) atomically with INSERT ... ON CONFLICT DO NOTHING (purged after 7d)",
        "Enforces constant-time internal secret on REST & WS handshake plus STOMP SUBSCRIBE participant ACLs",
        "Publishes chat-messages and chat-read-receipts after commit; every instance consumes via unique UUID group",
      ],
      overview: {
        what: "The real-time messaging engine combining relational metadata (PostgreSQL), wide-column message history (Cassandra), in-memory STOMP pub/sub, and Kafka broadcast fan-out for horizontal scaling.",
        why: "Separates high-volume append/time-series message storage (Cassandra) from transactional metadata and atomic idempotency claims (PostgreSQL), while decoupling notifications and cross-instance delivery via Kafka.",
        ownership: "Owns conversations, processed_messages, Cassandra keyspace chat_core, topics chat-messages & chat-read-receipts (+ .DLT), and chat.* Micrometer counters.",
        separation: "Zero Spring Security filter chain and zero JWT parsing — trusts only gateway-authenticated internal headers validated in constant time.",
      },
      architecture: {
        basePackage: "com.ashutosh.core_service",
        layers: [
          { layer: "Security Boundary", classes: ["security.InternalGatewayFilter", "security.WebSocketHandshakeAuthInterceptor", "security.StompConnectAuthInterceptor (CONNECT/SUBSCRIBE/SEND ACL)", "security.UserContext", "security.UserPrincipal"] },
          { layer: "Presentation", classes: ["controller.ChatController (4 REST + /app/chat.send + @MessageExceptionHandler)", "controller.CoreTestController (/test, /me)", "controller.GlobalExceptionHandler"] },
          { layer: "Domain Services", classes: ["service.ChatService (@Transactional, REQUIRES_NEW race handler, afterCommit Kafka)", "service.ProcessedMessageCleanupTask (@Scheduled 03:00 daily, 7d retention)"] },
          { layer: "Messaging & Real-Time", classes: ["kafka.ChatMessageProducer (virtual-thread fallback)", "kafka.ChatMessageFanoutListener (UUID group)", "kafka.MessageReadFanoutListener (UUID group)", "websocket.WebSocketConfig", "websocket.ChatMessageBroadcaster"] },
          { layer: "Persistence", classes: ["repository.jpa.ConversationRepository", "repository.jpa.ProcessedMessageRepository", "repository.cassandra.ChatMessageCassandraRepository", "entity.Conversation", "entity.ProcessedMessage", "entity.cassandra.ChatMessageCassandra", "entity.cassandra.MessageKey"] },
          { layer: "Config", classes: ["config.CassandraConfig", "config.JpaConfig", "config.KafkaProducerConfig (4 NewTopics, 3p)", "config.KafkaListenerConfig (ErrorHandlingDeserializer + DelegatingByTypeSerializer DLT)"] },
        ],
      },
      flowScenario: "message-send",
      communication: [
        { type: "REST / WS", direction: "Inbound", detail: "/api/core/** and /ws-chat (+ /ws-chat-sockjs) exclusively through API-GATEWAY-SERVICE." },
        { type: "PostgreSQL", direction: "Outbound", detail: "core_service_chat — conversations & processed_messages (Flyway V1–V2, ddl-auto: validate)." },
        { type: "Cassandra", direction: "Outbound", detail: "chat_core.messages_by_conversation (partition key: conversation_id, clustering: sent_at ASC, message_id ASC)." },
        { type: "Kafka", direction: "Produce & Consume", detail: "Produces to chat-messages & chat-read-receipts (key=conversationId); consumes both via unique UUID groups for broadcast fan-out." },
      ],
      codeExcerpt: {
        file: "CORE-SERVICE/src/main/java/com/ashutosh/core_service/kafka/ChatMessageFanoutListener.java",
        lang: "java",
        code: `@Component
@ConditionalOnProperty(name = "kafka.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class ChatMessageFanoutListener {

    private final ChatMessageBroadcaster broadcaster;

    @KafkaListener(
            topics = "\${kafka.topics.chat-messages:chat-messages}",
            groupId = "#{'core-service-ws-fanout-' + T(java.util.UUID).randomUUID().toString()}"
    )
    public void onChatMessage(ChatMessageEvent event) {
        log.debug("[CORE-SERVICE Kafka fan-out] Broadcasting message {} to local WebSocket clients",
                event.getMessageId());

        ChatMessageDto dto = ChatMessageDto.fromKafkaEvent(event);
        broadcaster.broadcast(dto, event.getConversationId(), event.getRecipientId());
    }
}`,
      },
      failureHandling: [
        "If Kafka publish fails or broker is unreachable, ChatMessageProducer falls back to local ChatMessageBroadcaster on a virtual thread (off the Kafka network thread). Stored messages remain readable via REST history.",
        "Concurrent conversation creation races trigger REQUIRES_NEW + DataIntegrityViolationException catch + re-fetch.",
        "Consumer errors retry 3 times with ExponentialBackOff (1s, 2x) before DelegatingByTypeSerializer publishes poison pills as raw bytes to <topic>.DLT (updated in this repo!).",
        "Known limitation: no transactional outbox between Cassandra, PostgreSQL, and Kafka — a crash between DB save and Kafka publish leaves history intact but skips real-time push/email.",
      ],
      testing: {
        testCount: 53,
        classes: [
          "CoreServiceApplicationTests",
          "ChatServiceTest (19 tests — send, idempotency, race loser, pagination, read receipt, Kafka-disabled fallback)",
          "ChatControllerTest",
          "CoreTestControllerTest",
          "ChatMessageProducerTest",
          "KafkaListenerConfigTest (2 tests — consumer factories + DLT DelegatingByTypeSerializer factory)",
          "StompConnectAuthInterceptorTest",
          "WebSocketHandshakeAuthInterceptorTest (4 tests)",
        ],
        cmdWin: "cd CORE-SERVICE; .\\mvnw.cmd test",
        cmdUnix: "cd CORE-SERVICE && ./mvnw test",
      },
    },
    {
      id: "notification-service",
      name: "NOTIFICATION-SERVICE",
      shortName: "Notification",
      port: 8084,
      color: "#fbbf24",
      role: "Async Email Dispatch, Retry/DLT & Delivery Audit",
      summary: "Consumes chat-messages using a stable competing consumer group, deduplicates deliveries in PostgreSQL, sends XSS-escaped MIME HTML emails via SMTP/Mailpit, and routes poison pills to chat-messages.DLT.",
      database: "PostgreSQL (notification_service_chat)",
      protocols: ["Kafka Consumer & DLT Producer", "REST (HTTP)", "SMTP", "JDBC / Flyway", "Eureka"],
      technologies: ["Spring Kafka 4.1.1", "Spring Mail", "Spring Data JPA + Flyway", "Micrometer", "OpenTelemetry", "Validation"],
      responsibilities: [
        "Consumes chat-messages in stable group notification-service-group (each event emailed once across replicas)",
        "Enforces DB-backed idempotency via uk_notification_message_id (status PENDING → SENT / FAILED)",
        "Escapes HTML (HtmlUtils.htmlEscape) and strips control chars to prevent email header/XSS injection",
        "Retries transient failures 3x (1s→2s→4s) and routes non-retryable/exhausted records to chat-messages.DLT",
        "Serves user-scoped paginated /history (admin sees all) and self-only /test-mail (admin unrestricted)",
      ],
      overview: {
        what: "Event-driven email notification microservice decoupled from the real-time chat path via Apache Kafka, backed by a PostgreSQL delivery audit ledger.",
        why: "Slow or failing SMTP servers must never add latency to WebSocket chat delivery. Isolating notifications enables independent retries, dead-letter triage, and scaling.",
        ownership: "Owns PostgreSQL notification_service_chat (notification_logs table, Flyway V1), Kafka consumer group notification-service-group, and notifications.email.* metrics.",
        separation: "Zero synchronous coupling with CORE-SERVICE; communicates strictly via Kafka chat-messages events.",
      },
      architecture: {
        basePackage: "com.ashutosh.notification_service",
        layers: [
          { layer: "Security", classes: ["security.InternalGatewayFilter (constant-time)", "security.UserContext", "security.UserPrincipal (isAdmin())"] },
          { layer: "Kafka Layer", classes: ["config.KafkaConsumerConfig (ErrorHandlingDeserializer, DelegatingByTypeSerializer DLT, ExponentialBackOff, non-retryable exceptions)", "kafka.ChatMessageConsumer"] },
          { layer: "REST Layer", classes: ["controller.NotificationController (/health, /history, /test-mail)", "controller.GlobalExceptionHandler"] },
          { layer: "Domain & Persistence", classes: ["service.EmailNotificationService", "entity.NotificationLogEntity", "entity.NotificationStatus", "repository.NotificationLogRepository", "Flyway V1"] },
        ],
      },
      flowScenario: "message-send",
      communication: [
        { type: "Kafka", direction: "Consume / DLT Produce", detail: "Consumes chat-messages (auto-offset-reset: earliest); publishes failures to chat-messages.DLT." },
        { type: "REST", direction: "Inbound", detail: "/api/notifications/** via API-GATEWAY-SERVICE with X-Gateway-Internal-Secret." },
        { type: "PostgreSQL", direction: "Outbound", detail: "notification_service_chat.notification_logs (unique message_id + recipient indexes)." },
        { type: "SMTP", direction: "Outbound", detail: "Mailpit (:1025 local) or external SMTP (3s connect / 5s read & write timeouts)." },
      ],
      codeExcerpt: {
        file: "NOTIFICATION-SERVICE/src/main/java/com/ashutosh/notification_service/config/KafkaConsumerConfig.java",
        lang: "java",
        code: `ExponentialBackOff backOff = new ExponentialBackOff(1000L, 2.0);
backOff.setMaxAttempts(3);

DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
errorHandler.addNotRetryableExceptions(
        MailAuthenticationException.class,
        AddressException.class,
        IllegalArgumentException.class
);
return errorHandler;`,
      },
      failureHandling: [
        "Non-retryable errors (MailAuthenticationException, AddressException, IllegalArgumentException) bypass backoff and route straight to chat-messages.DLT.",
        "Transient SMTP errors retry 3 attempts with exponential backoff (1s initial, 2.0x multiplier) before DLT publishing.",
        "Concurrent duplicate Kafka deliveries hit uk_notification_message_id; DataIntegrityViolationException is caught and skipped if already SENT.",
        "POST /test-mail maps validation errors to 400 and SMTP delivery failures to 502 Bad Gateway while persisting FAILED audit details.",
      ],
      testing: {
        testCount: 27,
        classes: [
          "NotificationServiceApplicationTests",
          "KafkaConsumerConfigTest",
          "ChatMessageConsumerTest",
          "NotificationControllerTest",
          "EmailNotificationServiceTest (8 tests — idempotency, header sanitization, SMTP failures, non-retryable validation)",
        ],
        cmdWin: "cd NOTIFICATION-SERVICE; .\\mvnw.cmd test",
        cmdUnix: "cd NOTIFICATION-SERVICE && ./mvnw test",
      },
    },
  ],

  nodes: {
    client: { id: "client", label: "External Client", sub: "REST + STOMP", port: "Browser / Postman", x: 30, y: 185, w: 118, h: 66, color: "#38bdf8",
      desc: "Conceptual external client (browser, mobile app, or Postman). Frontend source code is intentionally excluded from this backend repository.",
      input: "User actions", output: "HTTPS/HTTP REST + WS upgrade with JWT Bearer or ?access_token=" },
    nginx: { id: "nginx", label: "Nginx LB", sub: "Reverse Proxy", port: ":8088", x: 182, y: 185, w: 110, h: 66, color: "#64748b",
      desc: "Edge reverse proxy adding security headers (nosniff, DENY, no-referrer), 30r/s rate limiting (burst 60), and 3600s WebSocket Upgrade timeouts.",
      input: "Client HTTP / WS", output: "Proxied to api_gateways upstream (:7070)" },
    gateway: { id: "gateway", label: "API-GATEWAY", sub: "WebFlux + R4J", port: ":7070", x: 326, y: 175, w: 136, h: 86, color: "#38bdf8",
      desc: "Zero-trust gateway: rejects bad paths, strips 6 spoofable headers, validates JWT + Redis blacklist (fail-closed), injects secret & user headers, rate limits, circuit breaks.",
      input: "Bearer JWT / WS ?access_token=", output: "X-Gateway-Internal-Secret + X-User-* headers" },
    eureka: { id: "eureka", label: "EUREKA", sub: "Service Registry", port: ":8761", x: 326, y: 40, w: 136, h: 64, color: "#818cf8",
      desc: "Netflix Eureka registry protected by HTTP Basic Auth. Tracks live instances every 30s renewal / 90s expiry.",
      input: "Service heartbeats", output: "lb:// & lb:ws:// instance lists" },
    auth: { id: "auth", label: "AUTH-SERVICE", sub: "OTP / JWT / Users", port: ":8082", x: 512, y: 40, w: 142, h: 72, color: "#60a5fa",
      desc: "Turnstile CAPTCHA, HMAC-SHA256 OTP, BCrypt users, JWT issuance, rotated refresh cookies with ROTATED: reuse detection, and Lua token-bucket limits.",
      input: "/api/auth/**, /api/users/**", output: "JWT, HTTP-only cookies, User JSON" },
    coreA: { id: "coreA", label: "CORE-SERVICE A", sub: "WS Broker + REST", port: ":8083", x: 512, y: 170, w: 142, h: 74, color: "#34d399",
      desc: "Chat engine instance A holding its own in-memory STOMP broker and unique UUID Kafka consumer groups for broadcast fan-out.",
      input: "STOMP /app/chat.send, REST", output: "Cassandra write, PG update, Kafka event" },
    coreB: { id: "coreB", label: "CORE-SERVICE B", sub: "Replica Instance", port: ":8086*", x: 512, y: 274, w: 142, h: 68, color: "#2dd4bf",
      desc: "Additional horizontal replica (*conceptual port for multi-instance demo). Receives every Kafka event via its own UUID consumer group.",
      input: "Kafka fan-out events", output: "Local STOMP push to its connected users" },
    notif: { id: "notif", label: "NOTIFICATION", sub: "Kafka Consumer", port: ":8084", x: 512, y: 372, w: 142, h: 72, color: "#fbbf24",
      desc: "Consumes chat-messages under stable group notification-service-group, deduplicates in PostgreSQL, sends SMTP email, routes failures to .DLT.",
      input: "Kafka chat-messages", output: "SMTP MIME email + notification_logs" },
    redis: { id: "redis", label: "Redis 7.4", sub: "Blacklist/OTP/RL", port: ":6379", x: 716, y: 36, w: 132, h: 68, color: "#fb7185",
      desc: "Stores JTI blacklist, user revocation timestamps, sessions, rotated refresh hashes, salted OTPs, Turnstile tokens, and Lua rate-limit buckets. Does NOT store WS sessions.",
      input: "Reactive & Sync commands", output: "Revocation bools, OTP state, tokens" },
    postgres: { id: "postgres", label: "PostgreSQL 16.8", sub: "3 Isolated DBs", port: ":5433", x: 716, y: 126, w: 132, h: 68, color: "#60a5fa",
      desc: "Hosts auth_service_chat, core_service_chat, and notification_service_chat with Flyway migrations and Hibernate ddl-auto: validate.",
      input: "JPA / native upsert SQL", output: "Users, conversations, idempotency, logs" },
    kafka: { id: "kafka", label: "Apache Kafka", sub: "KRaft · 3p + DLT", port: ":9092", x: 716, y: 224, w: 132, h: 78, color: "#a78bfa",
      desc: "Single-node KRaft broker hosting chat-messages, chat-read-receipts, and .DLT topics (3 partitions each, key=conversationId).",
      input: "ChatMessageEvent / ReadEvent", output: "Broadcast to Core UUID groups + Notif" },
    cassandra: { id: "cassandra", label: "Cassandra 4.1.8", sub: "chat_core", port: ":9042", x: 716, y: 326, w: 132, h: 68, color: "#2dd4bf",
      desc: "Wide-column message store keyed by ((conversation_id), sent_at, message_id) ASC with reverse-scan cursor pagination.",
      input: "Insert / Read receipt / Page scan", output: "Chronological chat history" },
    mailpit: { id: "mailpit", label: "Mailpit SMTP", sub: "Web UI :8025", port: ":1025", x: 716, y: 416, w: 132, h: 58, color: "#fbbf24",
      desc: "Local SMTP capture server and web inbox for inspecting OTP verification emails and Kafka-triggered chat alerts.",
      input: "MIME HTML/text email", output: "Web inbox preview" },
    recipient: { id: "recipient", label: "Recipient Client", sub: "Connected to B", port: "STOMP WS", x: 896, y: 268, w: 118, h: 76, color: "#34d399",
      desc: "Recipient connected to CORE-SERVICE B via WebSocket STOMP. Receives messages in real time even when sender is connected to CORE-SERVICE A.",
      input: "/topic/conversations/{id} + /user/queue/messages", output: "PATCH .../read receipt" },
  },

  edges: [
    { id: "e-client-nginx", from: "client", to: "nginx", color: "#38bdf8", label: "HTTP/WS" },
    { id: "e-nginx-gw", from: "nginx", to: "gateway", color: "#38bdf8", label: "Proxy" },
    { id: "e-gw-eureka", from: "gateway", to: "eureka", color: "#818cf8", label: "Discover", dashed: true },
    { id: "e-gw-redis", from: "gateway", to: "redis", color: "#fb7185", label: "Blacklist/RL", dashed: true },
    { id: "e-gw-auth", from: "gateway", to: "auth", color: "#60a5fa", label: "/api/auth" },
    { id: "e-gw-coreA", from: "gateway", to: "coreA", color: "#34d399", label: "WS/REST" },
    { id: "e-gw-notif", from: "gateway", to: "notif", color: "#fbbf24", label: "/api/notif" },
    { id: "e-auth-redis", from: "auth", to: "redis", color: "#fb7185", label: "OTP/Sess" },
    { id: "e-auth-pg", from: "auth", to: "postgres", color: "#60a5fa", label: "users" },
    { id: "e-auth-mail", from: "auth", to: "mailpit", color: "#fbbf24", label: "OTP Mail", dashed: true },
    { id: "e-coreA-pg", from: "coreA", to: "postgres", color: "#60a5fa", label: "conv/idem" },
    { id: "e-coreA-cass", from: "coreA", to: "cassandra", color: "#2dd4bf", label: "messages" },
    { id: "e-coreA-kafka", from: "coreA", to: "kafka", color: "#a78bfa", label: "publish" },
    { id: "e-kafka-coreA", from: "kafka", to: "coreA", color: "#34d399", label: "UUID grp A", dashed: true },
    { id: "e-kafka-coreB", from: "kafka", to: "coreB", color: "#2dd4bf", label: "UUID grp B", dashed: true },
    { id: "e-kafka-notif", from: "kafka", to: "notif", color: "#fbbf24", label: "notif grp" },
    { id: "e-coreB-rec", from: "coreB", to: "recipient", color: "#34d399", label: "STOMP" },
    { id: "e-notif-pg", from: "notif", to: "postgres", color: "#60a5fa", label: "audit", dashed: true },
    { id: "e-notif-mail", from: "notif", to: "mailpit", color: "#fbbf24", label: "alert mail" },
  ],

  scenarios: {
    "message-send": {
      title: "1. Real-Time Message Send (Cross-Instance)",
      description: "Alice (on CORE-SERVICE A) sends a STOMP message to Bob (on CORE-SERVICE B). No Redis user-to-instance mapping exists — Kafka UUID fan-out delivers to all replicas.",
      steps: [
        { node: "client", edge: "e-client-nginx", action: "STOMP SEND /app/chat.send", detail: "Alice sends {conversationId, recipientId, recipientEmail, content, idempotencyKey} over her established WebSocket session.", next: "Nginx LB (:8088)" },
        { node: "nginx", edge: "e-nginx-gw", action: "Reverse Proxy Pass", detail: "Nginx forwards the upgraded WebSocket connection with X-Real-IP, X-Forwarded-For, and 3600s idle timeout.", next: "API-GATEWAY-SERVICE (:7070)" },
        { node: "gateway", edge: "e-gw-redis", action: "Edge Auth (Already Verified at Upgrade)", detail: "At handshake, Gateway validated JWT + Redis blacklist (fail-closed), stripped access_token query param, and injected X-Gateway-Internal-Secret + X-User-* headers.", next: "CORE-SERVICE A (:8083)" },
        { node: "coreA", edge: "e-gw-coreA", action: "STOMP ACL & ChatController", detail: "StompConnectAuthInterceptor verifies the session Principal and allows SEND only to /app/*. ChatController invokes ChatService.sendMessage(principal, request).", next: "PostgreSQL (:5433)" },
        { node: "postgres", edge: "e-coreA-pg", action: "Atomic Idempotency Claim", detail: "Checks findBySenderIdAndIdempotencyKey, validates conversation participant/recipient, and executes native INSERT ... ON CONFLICT DO NOTHING on (sender_id, idempotency_key).", next: "Cassandra (:9042)" },
        { node: "cassandra", edge: "e-coreA-cass", action: "Persist Wide-Column Message", detail: "Writes ChatMessageCassandra to chat_core.messages_by_conversation with composite key ((conversation_id), sent_at ASC, message_id ASC).", next: "PostgreSQL (:5433)" },
        { node: "coreA", edge: "e-coreA-pg", action: "Update Preview, Unread++ & Sender ACK", detail: "Updates conversation preview + increments recipient unread count (optimistic locking @Version). Returns DTO immediately to Alice on /user/queue/message-sent.", next: "Apache Kafka (:9092)" },
        { node: "kafka", edge: "e-coreA-kafka", action: "afterCommit Publish (key=conversationId)", detail: "TransactionSynchronization.afterCommit() calls ChatMessageProducer.publishMessageEvent(). Partition key = conversationId preserves per-conversation ordering.", next: "All Consumers" },
        { node: "coreB", edge: "e-kafka-coreB", action: "Broadcast Fan-out (UUID Group)", detail: "Every CORE-SERVICE instance (A & B) joins chat-messages with its own random UUID consumer group so EVERY replica receives the event.", next: "Recipient Client (Bob)" },
        { node: "recipient", edge: "e-coreB-rec", action: "Local STOMP Push to Bob", detail: "CORE-SERVICE B pushes via SimpMessagingTemplate to /topic/conversations/{id} and /user/{bobId}/queue/messages. CORE-SERVICE A also receives the event for Alice's open tabs.", next: "Async Email Branch" },
        { node: "notif", edge: "e-kafka-notif", action: "Competing Consumer Email Dispatch", detail: "NOTIFICATION-SERVICE consumes under stable group notification-service-group (each message emailed ONCE even with multiple replicas), deduplicates via uk_notification_message_id.", next: "Mailpit SMTP (:1025)" },
        { node: "mailpit", edge: "e-notif-mail", action: "HTML/Plain MIME Delivery", detail: "Escaped HTML email delivered via SMTP (3x exponential backoff retry, then chat-messages.DLT on exhausted/non-retryable failures).", next: "Complete" },
      ],
    },
    "read-receipt": {
      title: "2. Read Receipt Lifecycle (PATCH + Fan-out)",
      description: "Bob marks a message READ via REST. Only the recipient is authorized, Cassandra is updated, unread count decrements, and read receipts fan out to all CORE-SERVICE replicas.",
      steps: [
        { node: "client", edge: "e-client-nginx", action: "PATCH .../read?sentAt={instant}", detail: "Bob calls PATCH /api/core/chat/conversations/{convId}/messages/{msgId}/read?sentAt=... with Authorization: Bearer <JWT>. Both sentAt and msgId are required for the Cassandra composite key.", next: "Nginx LB" },
        { node: "gateway", edge: "e-gw-redis", action: "Validate JWT + Redis Revocation", detail: "Gateway strips spoofed headers, checks Redis blacklist:jti:* and revoked:user:*, injects X-Gateway-Internal-Secret and Bob's X-User-* headers.", next: "CORE-SERVICE A" },
        { node: "coreA", edge: "e-gw-coreA", action: "InternalGatewayFilter + Auth Check", detail: "Constant-time MessageDigest.isEqual() verifies internal secret. ChatService verifies Bob is a conversation participant.", next: "Cassandra" },
        { node: "cassandra", edge: "e-coreA-cass", action: "Point Read & Status Update", detail: "Point-reads MessageKey(convId, sentAt, msgId), checks recipientId == Bob (else 403), skips if already READ, else upserts status=READ and read_at=now.", next: "PostgreSQL" },
        { node: "postgres", edge: "e-coreA-pg", action: "Decrement Unread Count", detail: "Decrements Bob's participant unread counter (clamped >= 0) and commits transaction.", next: "Kafka" },
        { node: "kafka", edge: "e-coreA-kafka", action: "Publish MessageReadEvent", detail: "afterCommit() publishes to chat-read-receipts (3 partitions, key=conversationId).", next: "CORE-SERVICE A & B" },
        { node: "coreB", edge: "e-kafka-coreB", action: "Broadcast Receipt to Clients", detail: "MessageReadFanoutListener (unique UUID group per instance) pushes to /topic/conversations/{conversationId}/receipts.", next: "Complete" },
      ],
    },
    "auth-flow": {
      title: "3. Auth, OTP Registration & JWT Rotation",
      description: "Full zero-trust onboarding path: Cloudflare Turnstile -> single-use token -> HMAC-SHA256 salted OTP -> BCrypt persistence -> JWT + rotated refresh cookies.",
      steps: [
        { node: "client", edge: "e-client-nginx", action: "POST /api/auth/captcha/verify", detail: "Client submits Turnstile captchaToken (test key 1x000...AA in local dev).", next: "API-GATEWAY" },
        { node: "gateway", edge: "e-gw-auth", action: "Public Allowlist + Rate Limit", detail: "Allows /api/auth/** without JWT, strips spoofable headers, enforces 20r/s (burst 40) Redis rate limit, routes via Eureka.", next: "AUTH-SERVICE" },
        { node: "auth", edge: "e-auth-redis", action: "Verify Turnstile & Issue Token", detail: "Calls Cloudflare siteverify (2s connect / 3s read), saves registration_token:{uuid} in Redis with 5-minute TTL.", next: "Client -> Register" },
        { node: "auth", edge: "e-auth-mail", action: "POST /register -> Pending + Salted OTP", detail: "Consumes registration_token via getAndDelete, stores pending_registration:{sha256(email)}, sends 6-digit OTP (stored as salt:HMAC-SHA256 with Lua resend/attempt caps).", next: "Mailpit SMTP" },
        { node: "postgres", edge: "e-auth-pg", action: "POST /verify-otp -> Save User", detail: "Atomic Lua script validates attempts <= 5, verifies HMAC in constant time, inserts User into auth_service_chat, deletes pending key afterCommit.", next: "Login" },
        { node: "auth", edge: "e-auth-redis", action: "POST /login -> Issue Token Pair", detail: "Evicts stale sessions, stores session:{sid}, refresh:{sha256}, user_sessions:{uid} in Redis pipeline; returns 600s accessToken + HTTP-only cookies.", next: "Complete" },
      ],
    },
    "service-discovery": {
      title: "4. Service Discovery & Direct-Access Rejection",
      description: "Shows how Eureka backs lb:// routing and how CORE-SERVICE/NOTIFICATION-SERVICE reject any request bypassing API Gateway.",
      steps: [
        { node: "eureka", edge: "e-gw-eureka", action: "Registry Sync (Every 5s)", detail: "All 4 microservices register with HTTP Basic Auth on Eureka (:8761). Gateway fetches fresh UP instance lists every 5 seconds.", next: "API-GATEWAY" },
        { node: "gateway", edge: "e-gw-coreA", action: "Trusted Gateway Path -> 200 OK", detail: "Gateway validates JWT and injects X-Gateway-Internal-Secret, X-User-Id, X-User-Email, X-User-Role, and X-Correlation-Id.", next: "CORE-SERVICE A" },
        { node: "coreA", edge: "e-gw-coreA", action: "Direct Call Blocked -> 403 JSON", detail: "Any direct request to :8083 or :8084 missing the exact constant-time secret is rejected by InternalGatewayFilter before reaching a controller (except /actuator/health|info|prometheus).", next: "Complete" },
      ],
    },
  },

  redisKeys: [
    { key: "blacklist:jti:{jti}", owner: "AUTH write · GW read", type: "STRING ('1')", ttl: "Remaining access JWT TTL", purpose: "Immediate access-token revocation on logout" },
    { key: "revoked:user:{userId}", owner: "AUTH write · GW read", type: "STRING (epoch ms)", ttl: "accessTokenExpiration (600s)", purpose: "Invalidates all tokens on password reset, reuse attack, or account disable" },
    { key: "registration_token:{uuid}", owner: "AUTH-SERVICE", type: "STRING ('Verified')", ttl: "5 minutes", purpose: "Single-use token consumed via getAndDelete on register, login, or forgot-password" },
    { key: "pending_registration:{sha256}", owner: "AUTH-SERVICE", type: "STRING (JSON)", ttl: "6 minutes (OTP+1)", purpose: "Temporarily holds BCrypt hash & name until OTP verified" },
    { key: "pending_forgot_password:{sha256}", owner: "AUTH-SERVICE", type: "STRING (JSON)", ttl: "6 minutes (OTP+1)", purpose: "Holds new BCrypt password hash awaiting OTP verification" },
    { key: "otp:{email}:code", owner: "AUTH-SERVICE", type: "STRING (salt:hmac)", ttl: "5 minutes", purpose: "Salted HMAC-SHA256 hash of 6-digit OTP (never stored in plaintext)" },
    { key: "otp:{email}:attempts", owner: "AUTH-SERVICE", type: "COUNTER", ttl: "5 minutes", purpose: "Atomic Lua guard invalidating OTP after 5 wrong guesses" },
    { key: "otp:{email}:resends", owner: "AUTH-SERVICE", type: "COUNTER", ttl: "10 minutes", purpose: "Atomic Lua resend gate capping max 3 resends" },
    { key: "session:{sessionId}", owner: "AUTH-SERVICE", type: "STRING (JSON)", ttl: "30 days max", purpose: "Stores userId, current/previous refresh hash, role, idle & absolute expiry" },
    { key: "refresh:{sha256(token)}", owner: "AUTH-SERVICE", type: "STRING (sid | ROTATED:sid)", ttl: "7 days (capped)", purpose: "Reverse binding + ROTATED: marker for refresh-token reuse detection" },
    { key: "user_sessions:{userId}", owner: "AUTH-SERVICE", type: "SET<sessionId>", ttl: "30 days", purpose: "Per-user session index for single-command eviction" },
    { key: "rl:tb:{prefix}:{user|ip}", owner: "AUTH-SERVICE", type: "HASH (tokens, last_updated)", ttl: "window + 1s", purpose: "Atomic Lua token-bucket rate limiter (@RateLimit)" },
  ],

  endpoints: [
    // API Gateway
    { service: "API-GATEWAY-SERVICE", method: "GET", path: "/api/gateway", auth: "Public", summary: "Gateway status check without disclosing internal ports", response: '{ "service": "API-GATEWAY-SERVICE", "status": "UP", "timestamp": "..." }' },
    // Auth Service
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/captcha/verify", auth: "Public · 10/400s", summary: "Verify Cloudflare Turnstile token and issue single-use registrationToken", request: '{ "captchaToken": "1x0000000000000000000000000000000AA" }', response: '{ "status": "CAPTCHA_OK", "registrationToken": "<uuid>" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/register", auth: "Public · 10/300s", summary: "Stage pending registration in Redis and send 6-digit OTP email", request: '{ "fullName": "Alice", "email": "alice@example.com", "password": "Password@123", "registrationToken": "<uuid>" }', response: '{ "message": "An OTP verification code has been sent to your email.", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/verify-otp", auth: "Public · 5/300s", summary: "Validate HMAC OTP (max 5 tries) and persist active user in PostgreSQL", request: '{ "email": "alice@example.com", "otp": "123456" }', response: '{ "message": "OTP verification successful.", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/resend-otp", auth: "Public · 6/300s", summary: "Resend registration OTP (Lua gate: max 3 per 10m)", request: '{ "email": "alice@example.com" }', response: '{ "message": "A new OTP verification code has been sent to your email.", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/login", auth: "Public · 5/300s", summary: "Authenticate with BCrypt, evict old sessions, issue JWT + HTTP-only cookies", request: '{ "email": "alice@example.com", "password": "Password@123", "registrationToken": "<uuid>" }', response: '{ "message": "Login successful.", "status": "OK", "accessToken": "<jwt>", "userId": "<uuid>" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/refresh", auth: "Cookie · 10/60s", summary: "Rotate refresh token cookie with reuse detection (ROTATED: marker)", request: "Cookies: refreshToken, sessionId", response: '{ "accessToken": "<new-jwt>", "userId": "<uuid>" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/logout", auth: "Bearer / Cookie", summary: "Blacklist access JTI in Redis, delete session/refresh keys, clear cookies", request: "Header: Authorization: Bearer <jwt> (optional)", response: '{ "message": "Logged out successfully", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/forgot-password", auth: "Public · 3/300s", summary: "Stage pending password reset in Redis and send OTP", request: '{ "email": "alice@example.com", "password": "NewPassword@123", "registrationToken": "<uuid>" }', response: '{ "message": "A new OTP verification code has been sent to your email.", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/forgot-password/verify-otp", auth: "Public · 5/300s", summary: "Update password hash, evict sessions & revoke all active access tokens", request: '{ "email": "alice@example.com", "otp": "123456" }', response: '{ "message": "Password has been reset successfully. Login Again !!!", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "POST", path: "/api/auth/forgot-password/resend-otp", auth: "Public · 5/300s", summary: "Resend password reset OTP and refresh pending TTL", request: '{ "email": "alice@example.com" }', response: '{ "message": "A new OTP verification code has been sent to your email.", "status": "OK" }' },
    { service: "AUTH-SERVICE", method: "GET", path: "/api/users/me", auth: "Bearer JWT", summary: "Return authenticated user's profile (userId, fullName, email, role)", response: '{ "userId": "<uuid>", "fullName": "Alice", "email": "alice@example.com", "role": "ROLE_USER" }' },
    { service: "AUTH-SERVICE", method: "GET", path: "/api/users/lookup?email=...", auth: "Bearer JWT", summary: "Lookup an active user by exact email (case-insensitive)", response: '{ "userId": "<uuid>", "fullName": "Bob", "email": "bob@example.com" }' },
    { service: "AUTH-SERVICE", method: "GET", path: "/api/users/search?q=...", auth: "Bearer JWT", summary: "Search active users by name or email (LIKE wildcards escaped, max 20)", response: '[{ "userId": "<uuid>", "fullName": "Bob", "email": "bob@example.com" }]' },
    // Core Service
    { service: "CORE-SERVICE", method: "GET", path: "/api/core/test", auth: "Gateway JWT", summary: "Trust-boundary probe verifying Gateway header injection", response: '{ "success": true, "message": "...", "data": { "service": "CORE-SERVICE", "status": "ACTIVE", ... } }' },
    { service: "CORE-SERVICE", method: "GET", path: "/api/core/me", auth: "Gateway JWT", summary: "Echo trusted UserPrincipal from ThreadLocal UserContext", response: '{ "success": true, "data": { "userId": "...", "email": "...", "role": "ROLE_USER" } }' },
    { service: "CORE-SERVICE", method: "GET", path: "/api/core/chat/conversations", auth: "Gateway JWT", summary: "List caller's conversations ordered by updated_at DESC with real unreadCount", response: '{ "success": true, "data": [{ "id": "<uuid>", "otherParticipantId": "...", "otherParticipantEmail": "...", "lastMessageContent": "...", "unreadCount": 2 }] }' },
    { service: "CORE-SERVICE", method: "POST", path: "/api/core/chat/conversations", auth: "Gateway JWT", summary: "Start or retrieve canonical 1:1 conversation (REQUIRES_NEW race handling)", request: '{ "recipientId": "<uuid>", "recipientEmail": "bob@example.com" }', response: '{ "success": true, "data": { "id": "<uuid>", "otherParticipantId": "...", "unreadCount": 0 } }' },
    { service: "CORE-SERVICE", method: "GET", path: "/api/core/chat/conversations/{id}/messages?limit=50&before=...", auth: "Gateway JWT + Participant", summary: "Paginated history from Cassandra (limit 1..200, returned chronologically ASC)", response: '{ "success": true, "data": [{ "id": "<uuid>", "conversationId": "<uuid>", "content": "Hello!", "status": "SENT", "sentAt": "..." }] }' },
    { service: "CORE-SERVICE", method: "PATCH", path: "/api/core/chat/conversations/{convId}/messages/{msgId}/read?sentAt=...", auth: "Gateway JWT + Recipient", summary: "Mark message READ in Cassandra, decrement unread count, emit chat-read-receipts", response: '{ "success": true, "data": { "id": "<uuid>", "status": "READ", "readAt": "..." } }' },
    // Notification Service
    { service: "NOTIFICATION-SERVICE", method: "GET", path: "/api/notifications/health", auth: "Gateway JWT", summary: "Service status metadata confirming active Kafka listener role", response: '{ "service": "NOTIFICATION-SERVICE", "status": "UP", "timestamp": "..." }' },
    { service: "NOTIFICATION-SERVICE", method: "GET", path: "/api/notifications/history?page=0&size=20", auth: "Gateway JWT", summary: "Paginated notification logs (own records for USER, all for ADMIN, max size 100)", response: '{ "content": [...], "page": 0, "size": 20, "totalElements": 1, "totalPages": 1 }' },
    { service: "NOTIFICATION-SERVICE", method: "POST", path: "/api/notifications/test-mail", auth: "Gateway JWT (Self / Admin)", summary: "Trigger SMTP test email (non-admins restricted to own email; 502 on SMTP failure)", request: '{ "recipientEmail": "alice@example.com", "content": "Test email body" }', response: '{ "success": true, "message": "Email sent successfully", "messageId": "<uuid>" }' },
  ],

  stompDestinations: [
    { dir: "CONNECT", dest: "/ws-chat?access_token=<jwt>", note: "Native WebSocket upgrade (SockJS fallback at /ws-chat-sockjs). Gateway validates & strips access_token." },
    { dir: "SEND", dest: "/app/chat.send", note: "SendMessageRequest payload; requires authenticated Principal. Only /app/* SEND allowed." },
    { dir: "SUBSCRIBE", dest: "/topic/conversations/{conversationId}", note: "Real-time conversation messages. ACL checks ConversationRepository participation." },
    { dir: "SUBSCRIBE", dest: "/topic/conversations/{conversationId}/receipts", note: "Real-time read receipts. ACL checks participation." },
    { dir: "SUBSCRIBE", dest: "/user/queue/messages", note: "Recipient personal delivery queue (matched against Principal.getName() == userId)." },
    { dir: "SUBSCRIBE", dest: "/user/queue/message-sent", note: "Immediate sender acknowledgement from @SendToUser." },
    { dir: "SUBSCRIBE", dest: "/user/queue/errors", note: "Structured ApiResponse validation/ACL error messages from @MessageExceptionHandler." },
  ],

  envVars: [
    { name: "POSTGRES_USER / PASSWORD", def: "postgres / dev default", scope: "Docker, AUTH, CORE, NOTIF" },
    { name: "REDIS_PASSWORD", def: "dev default", scope: "Docker, GW, AUTH" },
    { name: "CASSANDRA_CONTACT_POINTS / PORT", def: "localhost / 9042", scope: "CORE-SERVICE" },
    { name: "CASSANDRA_KEYSPACE / REPLICATION_FACTOR", def: "chat_core / 1", scope: "CORE-SERVICE" },
    { name: "SPRING_KAFKA_BOOTSTRAP_SERVERS", def: "localhost:9092 (kafka:29092 in Docker)", scope: "CORE, NOTIF" },
    { name: "KAFKA_ENABLED", def: "true", scope: "CORE, NOTIF" },
    { name: "SPRING_JWT_SECRET", def: "dev HS256 secret (min 32 bytes)", scope: "GW, AUTH (MUST MATCH)" },
    { name: "GATEWAY_INTERNAL_SECRET", def: "dev shared secret", scope: "GW, CORE, NOTIF (MUST MATCH)" },
    { name: "OTP_HMAC_SECRET", def: "dev secret (min 32 bytes)", scope: "AUTH-SERVICE" },
    { name: "SECURITY_BLACKLIST_FAIL_CLOSED", def: "true", scope: "API-GATEWAY-SERVICE" },
    { name: "EUREKA_USERNAME / PASSWORD", def: "eureka / dev default", scope: "All 5 services" },
    { name: "TURNSTILE_SITE_KEY / SECRET_KEY", def: "Cloudflare test key (blocked in prod)", scope: "AUTH-SERVICE" },
    { name: "MAIL_PROVIDER / SMTP_HOST / PORT", def: "smtp / localhost / 1025", scope: "AUTH, NOTIF" },
    { name: "CORS_ALLOWED_ORIGINS / WEBSOCKET_ALLOWED_ORIGINS", def: "localhost:3000,5173", scope: "GW, AUTH, CORE" },
    { name: "OTEL_EXPORTER_OTLP_TRACES_ENDPOINT", def: "http://localhost:4318/v1/traces", scope: "All 5 services" },
  ],

  alerts: [
    { name: "ServiceDown", expr: 'up{job=~"eureka|gateway|auth|core|notif"} == 0', for: "1m", sev: "critical" },
    { name: "HighHttp5xxErrorRate", expr: "5xx rate / total rate > 0.05", for: "2m", sev: "critical" },
    { name: "HighApiLatencyP95", expr: "P95 http_server_requests > 1.0s", for: "5m", sev: "warning" },
    { name: "CircuitBreakerOpen", expr: 'resilience4j_circuitbreaker_state{state="open"} == 1', for: "30s", sev: "warning" },
    { name: "HighJvmHeapUsage", expr: "heap used / heap max > 0.85", for: "5m", sev: "warning" },
    { name: "EmailNotificationFailures", expr: "increase(notifications_email_failed_total[5m]) > 0", for: "1m", sev: "warning" },
  ],
};
