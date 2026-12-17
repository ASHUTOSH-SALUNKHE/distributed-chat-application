# Complete Grafana & Observability Guide for Chat Application

This guide covers everything you need to query metrics, distributed traces, dashboards, service maps, and alerts in **Grafana** (`http://localhost:3000`) for all 5 microservices.

---

## 1. Access & Pre-Provisioned Architecture

| Tool | URL | Credentials / Notes |
| :--- | :--- | :--- |
| **Grafana** | [http://localhost:3000](http://localhost:3000) | `admin` / `admin` (override via `GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD` in `.env`) |
| **Prometheus** | [http://localhost:9090](http://localhost:9090) | Scrapes `/actuator/prometheus` on ports `8761, 7070, 8082, 8083, 8084` every `15s` |
| **Tempo** | [http://localhost:3200](http://localhost:3200) | Stores W3C distributed traces exported from Spring Boot via OTel Collector (`4318`) |
| **Loki** | [http://localhost:3100](http://localhost:3100) | Log aggregation endpoint configured via OTel Collector (`http://loki:3100/otlp`) |
| **OTel Collector** | `4317` (gRPC), `4318` (HTTP) | Receives OTLP telemetry from all 5 services and routes to Tempo / Loki / Prometheus |

### Pre-Provisioned Grafana Data Sources (`monitoring/grafana/provisioning/datasources/datasources.yml`)
1. **`Prometheus`** (`uid: prometheus`, **Default**) — Metrics + Exemplar links to Tempo.
2. **`Tempo`** (`uid: tempo`) — Distributed traces + **Service Map** (`nodeGraph`) + **Traces-to-Logs** link to Loki.
3. **`Loki`** (`uid: loki`) — Logs + `TraceID` derived field regex linking straight into Tempo.

---

## 2. Using Pre-Built Dashboards

1. Open **[http://localhost:3000](http://localhost:3000)** and sign in (`admin` / `admin`).
2. In the left sidebar, click **Dashboards**.
3. Open either of the two pre-provisioned dashboards:
   - **`Chat Platform Overview`** (`chat-platform-overview.json`):
     - **HTTP Throughput (req/s)** across all 5 services
     - **HTTP 5xx Error Rate**
     - **API Latency (P95)**
     - **Chat Messages Sent & Read Rate** (`chat_messages_sent_total`, `chat_messages_read_total`)
     - **Email Notifications Sent vs Failed** (`notifications_email_sent_total`, `notifications_email_failed_total`)
     - **JVM Heap Memory Utilization**
   - **`Microservices Health and Logs`** (`microservices-health-and-logs.json`):
     - **Microservices Scrape Status (`UP` / `DOWN`)**
     - **Circuit Breaker Open States** (`authCircuitBreaker`, `coreCircuitBreaker`, `notificationCircuitBreaker`)
     - **Authentication Endpoints & Auth Metrics** (`auth_logins_success_total`, `auth_logins_failed_total`, `auth_registrations_total`)
     - **Microservices Live Log Stream (Loki)**
4. Use the **Time Range picker** (top-right, e.g. `Last 15 minutes` or `Last 1 hour`) and **Refresh** (`15s`).

---

## 3. Querying Metrics in Grafana Explore (Prometheus / PromQL)

1. Left sidebar -> **Explore** (compass icon).
2. At the top-left dropdown, select **`Prometheus`**.
3. Switch query mode to **`Code`** (top-right of query box) to type raw PromQL, or use **`Builder`** for dropdowns.
4. Click **Run query** (`Shift + Enter`).

### Ready-to-Use PromQL Queries for This Project

#### A. Service Health & Scrape Availability
- **Check if all 5 microservices are UP (`1` = UP, `0` = DOWN):**
  ```promql
  up{job=~"eureka-service|api-gateway-service|auth-service|core-service|notification-service"}
  ```

#### B. HTTP Traffic, Latency & Errors (All 5 Services)
- **Request rate per microservice (requests/sec):**
  ```promql
  sum by (application) (rate(http_server_requests_seconds_count[1m]))
  ```
- **Request rate by endpoint URI and HTTP status on Auth Service:**
  ```promql
  sum by (uri, status) (rate(http_server_requests_seconds_count{application="AUTH-SERVICE"}[5m]))
  ```
- **HTTP 4xx Client Error rate per service:**
  ```promql
  sum by (application, status) (rate(http_server_requests_seconds_count{status=~"4.."}[5m]))
  ```
- **HTTP 5xx Server Error percentage per service:**
  ```promql
  sum by (application) (rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
  / clamp_min(sum by (application) (rate(http_server_requests_seconds_count[5m])), 0.001)
  ```
- **P95 Latency (95th percentile response time in seconds):**
  ```promql
  histogram_quantile(0.95, sum by (le, application) (rate(http_server_requests_seconds_bucket[5m])))
  ```
- **P99 Latency by URI on API Gateway:**
  ```promql
  histogram_quantile(0.99, sum by (le, uri) (rate(http_server_requests_seconds_bucket{application="API-GATEWAY-SERVICE"}[5m])))
  ```

#### C. API Gateway Security & Resilience4j Metrics
- **Gateway auth outcomes (success vs rejected vs blacklisted/revoked):**
  ```promql
  sum by (__name__) ({__name__=~"gateway_auth_(success|rejected|blacklisted)_total"})
  ```
- **Rate of rejected/blacklisted tokens per second:**
  ```promql
  rate(gateway_auth_rejected_total[5m])
  ```
  ```promql
  rate(gateway_auth_blacklisted_total[5m])
  ```
- **Circuit Breaker states (`1` = currently in that state):**
  ```promql
  resilience4j_circuitbreaker_state{application="API-GATEWAY-SERVICE"}
  ```
- **Show ONLY open circuit breakers:**
  ```promql
  resilience4j_circuitbreaker_state{state="open"} == 1
  ```
- **Circuit Breaker call failure rate (%):**
  ```promql
  resilience4j_circuitbreaker_failure_rate{application="API-GATEWAY-SERVICE"}
  ```

#### D. Auth Service Business Metrics
- **Total registrations, successful logins, failed logins, and password resets:**
  ```promql
  {__name__=~"auth_(registrations|password_resets)_total|auth_logins_(success|failed)_total"}
  ```
- **Failed login rate (brute-force detection):**
  ```promql
  rate(auth_logins_failed_total[5m])
  ```

#### E. Core Chat Service Business Metrics
- **Total messages sent, read, and conversations created:**
  ```promql
  {__name__=~"chat_(messages_sent|messages_read|conversations_created)_total"}
  ```
- **Chat message throughput (messages/sec):**
  ```promql
  rate(chat_messages_sent_total[1m])
  ```

#### F. Notification Service Email Metrics
- **Emails sent, failed, and deduplicated (idempotency skipped):**
  ```promql
  {__name__=~"notifications_email_(sent|failed|deduplicated)_total"}
  ```
- **Total emails failed in the last 15 minutes:**
  ```promql
  increase(notifications_email_failed_total[15m])
  ```

#### G. JVM, CPU, Threads & Database Pool Metrics
- **JVM Heap memory utilization (%):**
  ```promql
  sum by (application) (jvm_memory_used_bytes{area="heap"})
  / clamp_min(sum by (application) (jvm_memory_max_bytes{area="heap"}), 1)
  ```
- **Process CPU utilization (0.0 to 1.0):**
  ```promql
  process_cpu_usage
  ```
- **Live JVM threads per service:**
  ```promql
  jvm_threads_live_threads
  ```
- **HikariCP PostgreSQL active vs max connections:**
  ```promql
  hikaricp_connections_active
  ```
  ```promql
  hikaricp_connections_max
  ```

---

## 4. Querying Distributed Traces in Grafana (Tempo / TraceQL)

Every microservice logs `[<SERVICE>,<traceId>,<spanId>]` and exports spans to Tempo via OpenTelemetry (`4318`).

1. Open **Explore** -> select **`Tempo`** in the top-left datasource dropdown.
2. You have 3 ways to query Tempo:

### Method 1: Search UI (Easiest)
- Select **Query type: `Search`**.
- Filter by:
  - **Service Name**: e.g. `API-GATEWAY-SERVICE`, `AUTH-SERVICE`, `CORE-SERVICE`, `NOTIFICATION-SERVICE`, `EUREKA-SERVICE`.
  - **Span Name**: e.g. `http post /api/auth/login` or `http get /api/core/chat/conversations`.
  - **Min Duration**: e.g. `100ms` to find slow requests.
- Click a returned **Trace ID** to open the full waterfall timeline showing every hop (Client -> Gateway -> Auth/Core -> Postgres/Cassandra/Kafka -> Notification).

### Method 2: TraceQL Queries
Switch **Query type** to **`TraceQL`**:
- **All traces for `CORE-SERVICE`:**
  ```traceql
  { resource.service.name = "CORE-SERVICE" }
  ```
- **Slow traces (> 200ms) across the platform:**
  ```traceql
  { duration > 200ms }
  ```
- **Failed HTTP traces (status >= 400 or error spans):**
  ```traceql
  { status = error || span.http.response.status_code >= 400 }
  ```
- **Traces touching Kafka:**
  ```traceql
  { span.messaging.system = "kafka" }
  ```
- **Traces from API Gateway to Auth Service:**
  ```traceql
  { resource.service.name = "API-GATEWAY-SERVICE" } && { resource.service.name = "AUTH-SERVICE" }
  ```

### Method 3: Lookup by Trace ID from Console Logs
1. Copy the `traceId` printed inside any Spring Boot console log line:
   `INFO [CORE-SERVICE,675d1a2b3c4d5e6f78901234567890ab,1234567890abcdef]`
2. In Tempo Explore, choose **Query type: `TraceQL`** (or `Trace ID`), paste the 32-char hex `traceId`, and run query.

### Service Map (Dependency Graph)
In Tempo Explore, switch **Query type** to **`Service Graph`** (or click **Service Graph** inside any trace view) to visualize live service-to-service traffic, latency, and error rates calculated by Tempo's `metrics_generator`.

---

## 5. Querying Logs in Grafana (Loki / LogQL)

1. Open **Explore** -> select **`Loki`** in the top-left dropdown.
2. Example **LogQL** queries:
   - **All logs across all services:**
     ```logql
     {service_name=~".+"}
     ```
   - **Errors & warnings only for `CORE-SERVICE`:**
     ```logql
     {service_name="CORE-SERVICE"} |~ "(?i)(error|warn|exception)"
     ```
   - **Filter logs for a specific Trace ID:**
     ```logql
     {service_name=~".+"} |= "675d1a2b3c4d5e6f78901234567890ab"
     ```
   *(Note: Spring Boot 4's `spring-boot-starter-opentelemetry` configures the OTel `SdkLoggerProvider` (`OtlpLoggingAutoConfiguration`). To forward Logback console output into `SdkLoggerProvider` -> Loki in addition to console MDC logs, add `io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0` or Promtail/Alloy.)*

---

## 6. Alert Rules & Creating Custom Panels

### Pre-Configured Prometheus Alert Rules (`monitoring/prometheus/alert-rules.yml`)
View active/pending/firing alerts at **[http://localhost:9090/alerts](http://localhost:9090/alerts)** (or inside Grafana under **Alerting -> Alert rules** when linked to Prometheus):
1. `ServiceDown` (`up == 0` for `1m`)
2. `HighHttp5xxErrorRate` (> 5% 5xx for `2m`)
3. `HighApiLatencyP95` (P95 > 1.0s for `5m`)
4. `CircuitBreakerOpen` (`resilience4j_circuitbreaker_state{state="open"} == 1` for `30s`)
5. `HighJvmHeapUsage` (> 85% heap for `5m`)
6. `EmailNotificationFailures` (`increase(notifications_email_failed_total[5m]) > 0`)

### Add Your Own Panel in Grafana
1. Open **`Chat Platform Overview`** -> click **Edit** (top-right) -> **Add -> Visualization**.
2. Choose datasource **`Prometheus`**, switch to **`Code`**, and paste any PromQL query above (for example `sum by (name, state) (resilience4j_circuitbreaker_state)`).
3. Set **Panel title** and **Unit** (e.g. `reqps`, `s`, `percentunit`, `short`), click **Apply**, then **Save dashboard**.
