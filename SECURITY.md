# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in this project, please **do not** open a public GitHub issue with exploit details.

Instead, report it privately via GitHub Security Advisories (the **Security -> Report a vulnerability** tab on the repository) and include:

- Affected microservice(s) and endpoint/file path.
- Steps to reproduce or a minimal proof of concept.
- Potential impact and suggested remediation, if known.

## Security Architecture Highlights

- **Edge & Zero-Trust Routing:** `API-GATEWAY-SERVICE` validates JWT signatures, issuer (`chat-auth-service`), audience (`chat-platform`), `token_type` (`ACCESS`), expiration, and Redis revocation state (fail-closed by default), strips spoofed client headers, and injects `X-Gateway-Internal-Secret`, `X-User-Id`, `X-User-Email`, and `X-User-Role`.
- **Constant-Time Verification:** `CORE-SERVICE` and `NOTIFICATION-SERVICE` enforce `X-Gateway-Internal-Secret` using `MessageDigest.isEqual` on both REST and WebSocket handshake entrypoints.
- **Session & Token Hardening:** Short-lived access tokens (`600s` default), rotated HTTP-only refresh cookies with `ROTATED:` reuse detection in Redis, per-JTI blacklisting, and user-level revocation timestamps.
- **OTP & Abuse Protection:** Salted HMAC-SHA256 OTP storage with atomic Redis Lua scripts, attempt caps, resend gates, Cloudflare Turnstile verification, and atomic Redis token-bucket rate limiting.
- **Production Notice:** Default credentials in `application.yml`, `docker-compose.yml`, and `.env.example` are strictly for **local development**. Always override every secret, restrict `CORS_ALLOWED_ORIGINS` and `WEBSOCKET_ALLOWED_ORIGINS`, enable TLS, set `COOKIE_SECURE=true`, and configure non-dummy Turnstile keys in production.
