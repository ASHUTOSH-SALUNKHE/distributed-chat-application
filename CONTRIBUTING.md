# Contributing to Distributed Real-Time Chat Application

Thank you for your interest in contributing! This repository contains the backend microservices platform (`EUREKA-SERVICE`, `API-GATEWAY-SERVICE`, `AUTH-SERVICE`, `CORE-SERVICE`, `NOTIFICATION-SERVICE`), infrastructure configuration, observability stack, and interactive architecture documentation.

## Scope & Repository Rules

- This repository is **backend-only**. Do not commit frontend source code, frontend build artifacts, or local IDE state.
- Never commit `.env` files, real API keys, SMTP credentials, JWT secrets, private certificates, or personal data.
- Preserve existing API contracts and trust boundaries (all external traffic must enter via `API-GATEWAY-SERVICE` or Nginx; downstream services enforce `X-Gateway-Internal-Secret`).

## Development Workflow

1. **Fork and branch** from `main`:
   ```bash
   git checkout -b feat/short-description
   ```
2. **Follow established conventions**:
   - Java 21, Spring Boot 4.1.1, Spring Cloud 2025.1.3.
   - Constructor-based dependency injection (`@RequiredArgsConstructor` or explicit constructor).
   - DTO boundaries with Jakarta Bean Validation (`@Valid`) and centralized exception handling (`@RestControllerAdvice`).
   - Database schema changes must be delivered via Flyway migrations (`src/main/resources/db/migration/V{n}__*.sql`) with `ddl-auto: validate` preserved.
   - Constant-time comparison (`MessageDigest.isEqual`) for shared secrets and tokens.
   - Update tests for every behavioral change and avoid claiming tests passed unless executed locally or in CI.
3. **Run tests for affected services** (or all 5 services):
   - Windows (PowerShell):
     ```powershell
     cd <SERVICE-DIR>
     .\mvnw.cmd test
     ```
   - macOS / Linux:
     ```bash
     cd <SERVICE-DIR>
     ./mvnw test
     ```
4. **Update documentation**:
   - If endpoints, events, configuration keys, or schemas change, update `README.md` and `docs/js/data.js` so the interactive architecture website stays accurate.
5. **Open a Pull Request** using the provided PR template, summarizing the problem, solution, tests executed, and any limitations.

## Commit Message Style

Use clear, concise conventional commit prefixes:

- `feat(core): add typing indicator STOMP mapping`
- `fix(gateway): handle malformed percent-encoded paths`
- `docs(arch): update Cassandra partition diagram`
- `test(auth): cover expired refresh token rotation`
- `ci: cache maven dependencies per service`

## Code Review Checklist

- No hardcoded production secrets or disabled security checks.
- No blocking I/O added on reactive Netty event loops in `API-GATEWAY-SERVICE`.
- Structured logging preserves correlation/trace context and never logs secrets, passwords, OTPs, or raw JWTs.
- All CI checks pass on Java 21.
