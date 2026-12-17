/* ============================================================================
   Distributed Real-Time Chat Application — SPA Router & Page Renderer
   Zero build step · GitHub Pages ready · Accessible keyboard navigation
   ============================================================================ */

(function () {
  const D = window.CHAT_DOCS;
  const contentEl = document.getElementById("page-content");
  const breadcrumbsEl = document.getElementById("breadcrumbs");
  const sidebarEl = document.getElementById("sidebar");
  const backdropEl = document.getElementById("sidebar-backdrop");
  const searchInput = document.getElementById("global-search");
  const searchResults = document.getElementById("search-results");

  let activeDestroyables = [];

  function cleanupActive() {
    activeDestroyables.forEach((d) => { try { d.destroy(); } catch (_) {} });
    activeDestroyables = [];
  }

  function esc(s) {
    return String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  function highlightJava(raw) {
    let s = esc(raw);
    const strings = [];
    s = s.replace(/"(?:\\.|[^"\\])*"/g, (m) => { strings.push(m); return `\u0001STR${strings.length - 1}\u0001`; });
    const comments = [];
    s = s.replace(/(\/\/[^\n]*)/g, (m) => { comments.push(m); return `\u0001COM${comments.length - 1}\u0001`; });
    s = s.replace(/(@[A-Za-z_][A-Za-z0-9_]*)/g, '<span class="tok-ann">$1</span>');
    s = s.replace(/\b(package|import|public|private|protected|class|interface|record|extends|implements|return|new|if|else|for|while|try|catch|finally|throw|throws|void|boolean|int|long|final|static|null|true|false)\b/g, '<span class="tok-kw">$1</span>');
    s = s.replace(/\b(\d+(?:L|ms)?)\b/g, '<span class="tok-num">$1</span>');
    s = s.replace(/\u0001STR(\d+)\u0001/g, (_, i) => `<span class="tok-str">${strings[i]}</span>`);
    s = s.replace(/\u0001COM(\d+)\u0001/g, (_, i) => `<span class="tok-com">${comments[i]}</span>`);
    return s;
  }

  function codeBlock(title, code, isJava = false) {
    const id = "cb-" + Math.random().toString(36).slice(2, 9);
    const body = isJava ? highlightJava(code) : esc(code);
    return `
      <div class="code-block">
        <div class="code-header">
          <span>${esc(title)}</span>
          <button class="copy-btn" data-copy-target="${id}">Copy</button>
        </div>
        <pre><code id="${id}">${body}</code></pre>
      </div>
    `;
  }

  function footerHtml() {
    return `
      <footer class="page-footer">
        <div>Backend-only distributed systems repository · Spring Boot ${D.springBootVersion || D.repo.springBootVersion} · Java ${D.repo.javaVersion} · ${D.repo.license} License</div>
        <div style="display:flex;gap:14px">
          <a href="#microservices">Microservices</a>
          <a href="#flow">Request Flow</a>
          <a href="${D.repo.githubUrl}" target="_blank" rel="noopener">GitHub</a>
        </div>
      </footer>
    `;
  }

  function setBreadcrumbs(items) {
    breadcrumbsEl.innerHTML = items.map((it, i) => {
      if (i === items.length - 1) return `<span class="current">${esc(it.label)}</span>`;
      return `<a href="${it.href}">${esc(it.label)}</a><span class="sep">/</span>`;
    }).join("");
  }

  function highlightNav(routeKey) {
    document.querySelectorAll(".nav-link").forEach((el) => {
      const r = el.getAttribute("data-route");
      const active = r === routeKey || (routeKey.startsWith("service/") && r === "microservices");
      el.classList.toggle("active", active);
    });
  }

  function closeMobileSidebar() {
    sidebarEl.classList.remove("open");
    backdropEl.classList.remove("open");
  }

  function bindCopyButtons() {
    contentEl.querySelectorAll(".copy-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = document.getElementById(btn.dataset.copyTarget);
        if (!target) return;
        const text = target.textContent;
        if (navigator.clipboard) {
          navigator.clipboard.writeText(text).then(() => {
            btn.textContent = "Copied";
            setTimeout(() => (btn.textContent = "Copy"), 1400);
          });
        }
      });
    });
  }

  /* ============================= MINI HERO SVG ============================= */
  function heroMiniSvg() {
    return `
      <svg viewBox="0 0 460 280" role="img" aria-label="Miniature animated distributed architecture diagram">
        <defs>
          <linearGradient id="hg" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="#38bdf8"/><stop offset="1" stop-color="#818cf8"/>
          </linearGradient>
        </defs>
        <path d="M 88 140 L 178 140" stroke="#38bdf8" stroke-width="1.8" class="dash-animated"/>
        <path d="M 220 112 L 220 66" stroke="#818cf8" stroke-width="1.4" stroke-dasharray="4 4"/>
        <path d="M 254 128 C 282 128, 282 66, 314 66" fill="none" stroke="#60a5fa" stroke-width="1.5" class="dash-animated"/>
        <path d="M 254 140 L 314 140" stroke="#34d399" stroke-width="1.8" class="dash-animated"/>
        <path d="M 254 152 C 282 152, 282 214, 314 214" fill="none" stroke="#fbbf24" stroke-width="1.5" class="dash-animated"/>
        <path d="M 380 140 L 418 140" stroke="#a78bfa" stroke-width="1.8" class="dash-animated"/>
        <path d="M 380 214 C 412 214, 412 162, 418 162" fill="none" stroke="#a78bfa" stroke-width="1.3" stroke-dasharray="3 4"/>

        <rect x="16" y="114" width="72" height="52" rx="10" fill="#101b33" stroke="#38bdf8"/>
        <text x="52" y="138" text-anchor="middle" fill="#f8fafc" font-size="11" font-weight="700">Client</text>
        <text x="52" y="153" text-anchor="middle" fill="#38bdf8" font-size="8.5" font-family="monospace">WS / REST</text>

        <rect x="174" y="110" width="84" height="60" rx="10" fill="#13223b" stroke="url(#hg)" stroke-width="1.6"/>
        <text x="216" y="137" text-anchor="middle" fill="#f8fafc" font-size="10.5" font-weight="700">Gateway</text>
        <text x="216" y="153" text-anchor="middle" fill="#7dd3fc" font-size="8.5" font-family="monospace">:7070 JWT</text>

        <rect x="174" y="22" width="84" height="44" rx="9" fill="#101b33" stroke="#818cf8" stroke-opacity="0.8"/>
        <text x="216" y="42" text-anchor="middle" fill="#f8fafc" font-size="10" font-weight="700">Eureka</text>
        <text x="216" y="56" text-anchor="middle" fill="#a5b4fc" font-size="8" font-family="monospace">:8761</text>

        <rect x="314" y="42" width="68" height="48" rx="9" fill="#101b33" stroke="#60a5fa"/>
        <text x="348" y="64" text-anchor="middle" fill="#f8fafc" font-size="10" font-weight="700">Auth</text>
        <text x="348" y="79" text-anchor="middle" fill="#93c5fd" font-size="8" font-family="monospace">:8082</text>

        <rect x="314" y="114" width="68" height="52" rx="9" fill="#102535" stroke="#34d399" stroke-width="1.5"/>
        <text x="348" y="137" text-anchor="middle" fill="#f8fafc" font-size="10" font-weight="700">Core</text>
        <text x="348" y="152" text-anchor="middle" fill="#6ee7b7" font-size="8" font-family="monospace">:8083 WS</text>

        <rect x="314" y="190" width="68" height="48" rx="9" fill="#101b33" stroke="#fbbf24"/>
        <text x="348" y="212" text-anchor="middle" fill="#f8fafc" font-size="10" font-weight="700">Notif</text>
        <text x="348" y="227" text-anchor="middle" fill="#fde68a" font-size="8" font-family="monospace">:8084</text>

        <rect x="412" y="110" width="38" height="68" rx="8" fill="#161b33" stroke="#a78bfa"/>
        <text x="431" y="140" text-anchor="middle" fill="#ddd6fe" font-size="8" font-weight="700" transform="rotate(-90 431 140)">KAFKA 3p</text>

        <text x="230" y="264" text-anchor="middle" fill="#64748b" font-size="9" font-family="monospace">PostgreSQL · Cassandra · Redis · OTel · Prometheus · Grafana · Tempo · Loki</text>
      </svg>
    `;
  }

  /* ============================= SERVICE CARDS ============================= */
  function serviceCardsHtml() {
    return `<div class="grid-3">${D.microservices.map((s) => `
      <div class="card clickable svc-card" style="--svc-color:${s.color}" data-nav="service/${s.id}" tabindex="0" role="link" aria-label="View ${s.name} details">
        <div class="svc-head">
          <div>
            <div class="svc-name">${esc(s.name)}</div>
            <div style="font-size:0.78rem;color:var(--text-muted);margin-top:2px">${esc(s.role)}</div>
          </div>
          <span class="svc-port">:${s.port}</span>
        </div>
        <p style="font-size:0.83rem;margin:0">${esc(s.summary)}</p>
        <ul class="svc-list">${s.responsibilities.slice(0, 3).map((r) => `<li>${esc(r)}</li>`).join("")}</ul>
        <div style="display:flex;flex-wrap:wrap;gap:5px">${s.protocols.slice(0, 3).map((p) => `<span class="chip">${esc(p)}</span>`).join("")}</div>
        <div class="svc-meta">
          <span>${esc(s.database)}</span>
          <span class="cta">Explore →</span>
        </div>
      </div>
    `).join("")}</div>`;
  }

  function bindNavCards() {
    contentEl.querySelectorAll("[data-nav]").forEach((el) => {
      const go = () => { window.location.hash = "#" + el.dataset.nav; };
      el.addEventListener("click", go);
      el.addEventListener("keydown", (ev) => {
        if (ev.key === "Enter" || ev.key === " ") { ev.preventDefault(); go(); }
      });
    });
  }

  /* ============================= PAGES ============================= */
  function renderHome() {
    setBreadcrumbs([{ label: "Home" }]);
    contentEl.innerHTML = `
      <section class="hero">
        <div>
          <span class="eyebrow"><span class="dot"></span>Backend Microservices · Java 21 · Spring Boot 4.1.1</span>
          <h1><span class="gradient-text">${esc(D.repo.name)}</span></h1>
          <p class="lead">A deep dive into building a scalable real-time messaging platform using microservices, event-driven architecture, polyglot persistence, zero-trust edge security, and full OpenTelemetry observability.</p>
          <div class="btn-row">
            <a href="#flow" class="btn btn-primary">Explore Architecture →</a>
            <a href="#microservices" class="btn btn-secondary">View Microservices</a>
            <a href="#install" class="btn btn-secondary">Installation</a>
            <a href="${D.repo.githubUrl}" target="_blank" rel="noopener" class="btn btn-ghost">GitHub Repository ↗</a>
          </div>
          <div class="badges">
            <span class="chip cyan">Spring Cloud 2025.1.3</span>
            <span class="chip violet">Kafka 3.7 KRaft</span>
            <span class="chip emerald">Cassandra 4.1.8</span>
            <span class="chip amber">Redis 7.4 Lua</span>
            <span class="chip">PostgreSQL 16.8 + Flyway</span>
          </div>
        </div>
        <div class="hero-visual">${heroMiniSvg()}</div>
      </section>

      <div class="metrics-grid">
        ${D.metrics.map((m) => `
          <div class="metric-card">
            <strong>${esc(m.value)}</strong>
            <span>${esc(m.label)}</span>
            <small>${esc(m.detail)}</small>
          </div>
        `).join("")}
      </div>

      <h2>Microservices at a Glance</h2>
      <p>Click any microservice card to inspect its internal packages, request flow animation, real code excerpts, failure handling, and test suite.</p>
      ${serviceCardsHtml()}

      <h2>Technology Stack</h2>
      <p>Only technologies verified directly in the Maven <code>pom.xml</code> files and <code>docker-compose.yml</code> are listed below.</p>
      <div class="tech-grid">
        ${D.techStack.map((t) => `
          <div class="tech-item">
            <div class="tech-dot" style="background:${t.color}22;color:${t.color};border:1px solid ${t.color}44">${esc(t.code)}</div>
            <div><strong>${esc(t.name)}</strong><span>${esc(t.meta)}</span></div>
          </div>
        `).join("")}
      </div>

      <h2>Architecture Preview</h2>
      <div class="diagram-frame">
        <img src="assets/diagrams/system-architecture.svg" alt="Full System Architecture Diagram" loading="lazy" />
      </div>

      <h2>Core Engineering Concepts Implemented</h2>
      <div class="grid-4">
        <div class="card"><h3>Zero-Trust Perimeter</h3><p>Edge JWT + fail-closed Redis blacklist, header stripping, constant-time secret verification, and STOMP SUBSCRIBE ACLs.</p></div>
        <div class="card"><h3>Cross-Instance Fan-out</h3><p>Every <code>CORE-SERVICE</code> instance consumes Kafka via a unique UUID group — zero sticky sessions, zero Redis user-to-node lookup.</p></div>
        <div class="card"><h3>Polyglot Persistence</h3><p>Transactional metadata &amp; idempotency in PostgreSQL; append-heavy chronological chat history in Cassandra.</p></div>
        <div class="card"><h3>Full Observability</h3><p>W3C trace propagation across HTTP &amp; Kafka into Tempo, Prometheus alerting (6 rules), Loki logs, and 2 Grafana dashboards.</p></div>
      </div>

      <div class="card" style="margin-top:34px;display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:16px;background:linear-gradient(120deg,rgba(14,165,233,0.12),rgba(99,102,241,0.08))">
        <div>
          <h3 style="margin:0 0 4px">Ready to run the distributed backend locally?</h3>
          <p style="margin:0">One PowerShell script or Docker Compose profile brings up all 5 services, 4 data engines, and observability.</p>
        </div>
        <div class="btn-row" style="margin:0">
          <a href="#install" class="btn btn-primary btn-sm">Get Started</a>
          <a href="#explorer-3d" class="btn btn-secondary btn-sm">Open 3D Explorer</a>
          <a href="#contributing" class="btn btn-ghost btn-sm">Contributing</a>
        </div>
      </div>
      ${footerHtml()}
    `;
    bindNavCards();
  }

  function renderArchitecture() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "System Architecture" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">System Architecture</span>
      <h1>Distributed Topology &amp; Scaling</h1>
      <p class="lead">Every external HTTP and WebSocket request enters through Nginx (<code>:8088</code>) or directly through <code>API-GATEWAY-SERVICE</code> (<code>:7070</code>). Downstream business services reject direct traffic lacking the gateway-injected shared secret.</p>
      <div class="btn-row" style="margin-top:12px;margin-bottom:18px">
        <a href="#flow" class="btn btn-primary btn-sm">Open Interactive Request Flow</a>
        <a href="#explorer-3d" class="btn btn-secondary btn-sm">Switch to 3D Explorer</a>
      </div>
      <div class="diagram-frame">
        <img src="assets/diagrams/system-architecture.svg" alt="Distributed Chat Application Architecture" />
      </div>
      <h2>Multi-Instance Horizontal Scaling Lab</h2>
      <p>Toggle replicas below to observe how unique UUID Kafka consumer groups remove the need for sticky sessions or a Redis user-to-server registry.</p>
      <div id="multi-lab"></div>
      <h2>Port &amp; Component Topology</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Component</th><th>Port(s)</th><th>Runtime</th><th>Primary Role</th></tr></thead>
          <tbody>
            <tr><td><code>Nginx LB</code></td><td><code>127.0.0.1:8088</code></td><td>Docker (nginx:1.27)</td><td>Edge reverse proxy, 30r/s rate limit, security headers, WS Upgrade</td></tr>
            <tr><td><code>EUREKA-SERVICE</code></td><td><code>8761</code></td><td>Host / Docker <code>--profile apps</code></td><td>Service registry with HTTP Basic Auth &amp; 15s eviction</td></tr>
            <tr><td><code>API-GATEWAY-SERVICE</code></td><td><code>7070</code></td><td>Host / Docker <code>--profile apps</code></td><td>Reactive WebFlux edge, JWT + Redis blacklist, Resilience4j</td></tr>
            <tr><td><code>AUTH-SERVICE</code></td><td><code>8082</code></td><td>Host / Docker <code>--profile apps</code></td><td>Turnstile, HMAC OTP, JWT issuance, refresh rotation, users</td></tr>
            <tr><td><code>CORE-SERVICE</code></td><td><code>8083</code></td><td>Host / Docker <code>--profile apps</code></td><td>Conversations, Cassandra history, STOMP broker, Kafka fan-out</td></tr>
            <tr><td><code>NOTIFICATION-SERVICE</code></td><td><code>8084</code></td><td>Host / Docker <code>--profile apps</code></td><td>Kafka competing consumer, SMTP dispatch, audit log, DLT</td></tr>
            <tr><td><code>PostgreSQL 16.8</code></td><td><code>127.0.0.1:5433</code></td><td>Docker</td><td>3 isolated DBs (<code>auth_service_chat</code>, <code>core_service_chat</code>, <code>notification_service_chat</code>)</td></tr>
            <tr><td><code>Redis 7.4</code></td><td><code>127.0.0.1:6379</code></td><td>Docker</td><td>AOF + password auth + <code>allkeys-lru</code> (256mb cap)</td></tr>
            <tr><td><code>Cassandra 4.1.8</code></td><td><code>127.0.0.1:9042</code></td><td>Docker</td><td>Keyspace <code>chat_core</code>, <code>ChatCluster</code>, <code>datacenter1</code></td></tr>
            <tr><td><code>Apache Kafka 3.7.0</code></td><td><code>9092</code> / <code>kafka:29092</code></td><td>Docker (KRaft)</td><td>Dual-listener broker, 3 partitions default, UI on <code>:8085</code></td></tr>
            <tr><td><code>Mailpit</code></td><td><code>1025</code> SMTP / <code>8025</code> UI</td><td>Docker</td><td>Local inbox capturing OTP &amp; chat notification emails</td></tr>
            <tr><td><code>Observability Stack</code></td><td><code>3000/9090/3200/3100/4318</code></td><td>Docker</td><td>Grafana, Prometheus, Tempo, Loki, OpenTelemetry Collector</td></tr>
          </tbody>
        </table>
      </div>
      ${footerHtml()}
    `;
    window.ScenarioVisualizers.mountMultiInstanceLab(document.getElementById("multi-lab"));
  }

  function renderMicroservices() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Microservices" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">5 Spring Boot Microservices</span>
      <h1>Microservices Explorer</h1>
      <p class="lead">Every backend module runs Spring Boot <code>4.1.1</code>, Spring Cloud <code>2025.1.3</code>, Java <code>21</code>, Actuator health probes, Prometheus metrics, and OpenTelemetry tracing. Select a service for its full engineering blueprint.</p>
      ${serviceCardsHtml()}
      <h2>Service Comparison Matrix</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Service</th><th>Port</th><th>Stack</th><th>Data Store</th><th>Tests</th><th>Key Pattern</th></tr></thead>
          <tbody>
            ${D.microservices.map((s) => `
              <tr>
                <td><a href="#service/${s.id}"><code>${esc(s.name)}</code></a></td>
                <td><code>${s.port}</code></td>
                <td>${esc(s.technologies[0])}</td>
                <td>${esc(s.database)}</td>
                <td><strong>${s.testing.testCount}</strong> passed</td>
                <td>${esc(s.role)}</td>
              </tr>
            `).join("")}
          </tbody>
        </table>
      </div>
      ${footerHtml()}
    `;
    bindNavCards();
  }

  function renderServiceDetail(id) {
    const s = D.microservices.find((m) => m.id === id) || D.microservices[0];
    setBreadcrumbs([
      { label: "Home", href: "#home" },
      { label: "Microservices", href: "#microservices" },
      { label: s.name },
    ]);

    contentEl.innerHTML = `
      <div style="display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:12px">
        <div>
          <span class="eyebrow" style="color:${s.color};border-color:${s.color}55;background:${s.color}18">Port :${s.port} · ${s.testing.testCount} Passing Tests</span>
          <h1 style="margin-bottom:6px">${esc(s.name)}</h1>
          <p class="lead">${esc(s.summary)}</p>
        </div>
        <a href="#microservices" class="btn btn-secondary btn-sm">← All Microservices</a>
      </div>

      <div class="badges" style="margin-bottom:18px">
        ${s.technologies.map((t) => `<span class="chip">${esc(t)}</span>`).join("")}
      </div>

      <h2>A. Overview</h2>
      <div class="grid-2">
        <div class="card"><h3>What it does</h3><p>${esc(s.overview.what)}</p><h3>Why it exists</h3><p>${esc(s.overview.why)}</p></div>
        <div class="card"><h3>What it owns</h3><p>${esc(s.overview.ownership)}</p><h3>Why separated</h3><p>${esc(s.overview.separation)}</p></div>
      </div>

      <h2>B. Internal Architecture</h2>
      <p>Base package: <code>${esc(s.architecture.basePackage)}</code></p>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Layer</th><th>Actual Classes / Components</th></tr></thead>
          <tbody>
            ${s.architecture.layers.map((l) => `
              <tr><td><strong>${esc(l.layer)}</strong></td><td>${l.classes.map((c) => `<code>${esc(c)}</code>`).join("<br/>")}</td></tr>
            `).join("")}
          </tbody>
        </table>
      </div>

      <h2>C. Interactive Request Flow</h2>
      <div id="svc-flow"></div>

      <h2>D. Communication</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Protocol</th><th>Direction</th><th>Implementation Details</th></tr></thead>
          <tbody>
            ${s.communication.map((c) => `<tr><td><span class="chip cyan">${esc(c.type)}</span></td><td>${esc(c.direction)}</td><td>${esc(c.detail)}</td></tr>`).join("")}
          </tbody>
        </table>
      </div>

      <h2>E. Important Implementation</h2>
      ${codeBlock(s.codeExcerpt.file, s.codeExcerpt.code, true)}

      <h2>F. Failure Handling &amp; Guarantees</h2>
      <div class="card">
        <ul class="svc-list" style="font-size:0.86rem;gap:8px">
          ${s.failureHandling.map((f) => `<li>${esc(f)}</li>`).join("")}
        </ul>
      </div>

      <h2>G. Testing (${s.testing.testCount} Automated Tests)</h2>
      <div class="grid-2">
        <div class="card">
          <h3>Test Classes</h3>
          <ul class="svc-list">${s.testing.classes.map((c) => `<li><code>${esc(c)}</code></li>`).join("")}</ul>
        </div>
        <div>
          ${codeBlock("Windows (PowerShell)", s.testing.cmdWin)}
          ${codeBlock("macOS / Linux", s.testing.cmdUnix)}
        </div>
      </div>

      <div style="display:flex;justify-content:space-between;flex-wrap:wrap;gap:10px;margin-top:26px">
        ${(() => {
          const i = D.microservices.findIndex((x) => x.id === s.id);
          const prev = D.microservices[(i - 1 + D.microservices.length) % D.microservices.length];
          const next = D.microservices[(i + 1) % D.microservices.length];
          return `
            <a href="#service/${prev.id}" class="btn btn-secondary btn-sm">← ${esc(prev.name)}</a>
            <a href="#service/${next.id}" class="btn btn-secondary btn-sm">${esc(next.name)} →</a>
          `;
        })()}
      </div>
      ${footerHtml()}
    `;
    bindCopyButtons();
    const ctrl = window.FlowSimulator.mount(document.getElementById("svc-flow"), { scenario: s.flowScenario });
    activeDestroyables.push(ctrl);
  }

  function renderFlow() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Message Flow" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Interactive Request Flow</span>
      <h1>Animated Distributed Message Flow</h1>
      <p class="lead">Select any scenario, press <strong>Play Flow</strong>, step forward/backward, adjust speed, enter fullscreen, or click any component node to inspect its inputs, outputs, and exact repository responsibilities.</p>
      <div id="main-flow"></div>
      <h2>End-to-End Static Sequence Overview</h2>
      <div class="diagram-frame">
        <img src="assets/diagrams/message-delivery-flow.svg" alt="Real-time message delivery flow" loading="lazy" />
      </div>
      ${footerHtml()}
    `;
    const ctrl = window.FlowSimulator.mount(document.getElementById("main-flow"), { scenario: "message-send" });
    activeDestroyables.push(ctrl);
  }

  function renderMessaging() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Distributed Messaging" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Kafka · Redis · WebSocket / STOMP</span>
      <h1>Distributed Messaging Labs</h1>
      <p class="lead">Explore exactly how Apache Kafka, Redis, WebSocket/STOMP, and multiple <code>CORE-SERVICE</code> replicas coordinate — verified directly against the Java implementation.</p>

      <h2>1. Kafka Topics, Partitions &amp; Consumer Groups</h2>
      <p>Topics <code>chat-messages</code> and <code>chat-read-receipts</code> (+ <code>.DLT</code> dead-letter topics) are created with <strong>3 partitions</strong> and replication factor <code>1</code> in local KRaft mode. Partition key = <code>conversationId</code> preserves ordering <em>per partition</em>, not globally across partitions.</p>
      <div id="lab-kafka"></div>

      <h2>2. Multiple Backend Instances (Fan-out vs Sticky Sessions)</h2>
      <div id="lab-multi"></div>

      <h2>3. Redis Architecture (Exact Keyspace — No WS Mapping)</h2>
      <div class="callout warn">
        <strong>Accuracy Note:</strong> Unlike architectures that store <code>USER_ID → SERVER_INSTANCE_ID</code> in Redis, this implementation does <strong>not</strong> store WebSocket connections or instance mappings in Redis. Cross-instance delivery is achieved entirely through Kafka unique-UUID fan-out consumer groups.
      </div>
      <div id="lab-redis"></div>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Key Pattern</th><th>Owner</th><th>Type</th><th>TTL</th><th>Purpose</th></tr></thead>
          <tbody>
            ${D.redisKeys.map((k) => `<tr><td><code>${esc(k.key)}</code></td><td>${esc(k.owner)}</td><td><code>${esc(k.type)}</code></td><td>${esc(k.ttl)}</td><td>${esc(k.purpose)}</td></tr>`).join("")}
          </tbody>
        </table>
      </div>

      <h2>4. WebSocket / STOMP Frame Lifecycle</h2>
      <p>Uses Spring's in-memory simple broker (<code>/topic</code>, <code>/queue</code>) with 10s heartbeats, 64KB max message size, SockJS fallback on <code>/ws-chat-sockjs</code>, and <code>StompConnectAuthInterceptor</code> enforcing participant ACLs on <code>SUBSCRIBE</code>.</p>
      <div id="lab-stomp"></div>
      ${footerHtml()}
    `;
    window.ScenarioVisualizers.mountKafkaLab(document.getElementById("lab-kafka"));
    window.ScenarioVisualizers.mountMultiInstanceLab(document.getElementById("lab-multi"));
    window.ScenarioVisualizers.mountRedisLab(document.getElementById("lab-redis"));
    window.ScenarioVisualizers.mountStompLab(document.getElementById("lab-stomp"));
  }

  function renderDatabase() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Database Architecture" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Polyglot Persistence</span>
      <h1>PostgreSQL &amp; Apache Cassandra Architecture</h1>
      <p class="lead">The platform deliberately pairs <strong>PostgreSQL 16.8</strong> (strong consistency, unique constraints, Flyway migrations, <code>ddl-auto: validate</code>) with <strong>Apache Cassandra 4.1.8</strong> (append-heavy partition-scoped chat history).</p>

      <h2>Apache Cassandra — Interactive Partition &amp; Cursor Explorer</h2>
      <div class="grid-3" style="margin-bottom:14px">
        <div class="card"><div class="kv-row"><span>Keyspace</span><span>chat_core</span></div><div class="kv-row"><span>Cluster</span><span>ChatCluster</span></div><div class="kv-row"><span>Datacenter</span><span>datacenter1</span></div></div>
        <div class="card"><div class="kv-row"><span>Strategy</span><span>SimpleStrategy</span></div><div class="kv-row"><span>Replication</span><span>RF=1 (env tunable)</span></div><div class="kv-row"><span>Durable Writes</span><span>true</span></div></div>
        <div class="card"><div class="kv-row"><span>Partition Key</span><span>conversation_id</span></div><div class="kv-row"><span>Clustering</span><span>sent_at, message_id</span></div><div class="kv-row"><span>Timeouts</span><span>3s req / 3s conn</span></div></div>
      </div>
      <div id="lab-cass"></div>

      <div class="callout warn">
        <strong>Production vs Local Topology:</strong> Local Docker runs a single Cassandra node with <code>CASSANDRA_REPLICATION_FACTOR=1</code> and <code>SchemaAction.CREATE_IF_NOT_EXISTS</code>. Production deployments should use a multi-node cluster with <code>NetworkTopologyStrategy</code>, RF=3, explicit schema migrations, and time-bucketed partition keys for ultra-long-lived conversations.
      </div>

      <h2>PostgreSQL — 3 Isolated Microservice Databases</h2>
      <p>Each stateful service owns its own database created via <code>init-db.sql</code> and versioned by Flyway (<code>spring.jpa.hibernate.ddl-auto: validate</code>).</p>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Database</th><th>Owner</th><th>Tables</th><th>Migrations</th><th>Key Constraints / Design</th></tr></thead>
          <tbody>
            <tr><td><code>auth_service_chat</code></td><td><code>AUTH-SERVICE</code></td><td><code>users</code></td><td>V1, V2, V3</td><td>UUID PK, <code>uk_users_email_lower</code>, BCrypt <code>password_hash</code>, <code>role</code> default <code>ROLE_USER</code></td></tr>
            <tr><td><code>core_service_chat</code></td><td><code>CORE-SERVICE</code></td><td><code>conversations</code>, <code>processed_messages</code></td><td>V1, V2</td><td>Canonical participant pair <code>uk_conversation_participants</code>, <code>@Version</code> lock, unread counters, sender-scoped <code>uk_processed_sender_idempotency</code> (7d cron purge)</td></tr>
            <tr><td><code>notification_service_chat</code></td><td><code>NOTIFICATION-SERVICE</code></td><td><code>notification_logs</code></td><td>V1</td><td><code>uk_notification_message_id</code> deduplication, composite indexes on <code>(recipient_id|email, created_at DESC)</code></td></tr>
          </tbody>
        </table>
      </div>
      ${footerHtml()}
    `;
    window.ScenarioVisualizers.mountCassandraLab(document.getElementById("lab-cass"));
  }

  function renderSecurity() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Security" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Defense-in-Depth Zero Trust</span>
      <h1>Security Architecture</h1>
      <p class="lead">External clients never reach downstream services directly. Identity is verified once at the reactive gateway, checked against Redis revocation state (fail-closed), and propagated across a constant-time shared-secret boundary.</p>
      <div class="diagram-frame">
        <img src="assets/diagrams/security-trust-chain.svg" alt="Zero-trust security boundary diagram" />
      </div>

      <h2>JWT Contract (Shared by AUTH-SERVICE &amp; API-GATEWAY-SERVICE)</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Claim</th><th>Access Token</th><th>Refresh Token</th></tr></thead>
          <tbody>
            <tr><td><code>iss</code></td><td><code>chat-auth-service</code></td><td><code>chat-auth-service</code></td></tr>
            <tr><td><code>aud</code></td><td><code>chat-platform</code></td><td><code>chat-auth-refresh</code></td></tr>
            <tr><td><code>token_type</code></td><td><code>ACCESS</code></td><td><code>REFRESH</code></td></tr>
            <tr><td><code>jti</code></td><td>UUID (blacklisted on logout)</td><td>UUID</td></tr>
            <tr><td><code>sub</code> / <code>userId</code> / <code>role</code></td><td>Email / UUID / <code>ROLE_*</code></td><td>Email only (minimal claims)</td></tr>
            <tr><td>Lifetime</td><td><code>600s</code> (10 min default)</td><td><code>604800s</code> (7d idle, 30d hard cap)</td></tr>
          </tbody>
        </table>
      </div>

      <h2>Hardening Mechanisms Verified in Source</h2>
      <div class="grid-2">
        <div class="card"><h3>Edge &amp; Gateway</h3><ul class="svc-list"><li>Path traversal / encoded-slash rejection (<code>400</code>)</li><li>Strips <code>X-Gateway-Internal-Secret</code>, <code>X-User-*</code>, <code>CF-Connecting-IP</code>, <code>Forwarded</code></li><li>Fail-closed <code>404</code> on unknown routes &amp; direct <code>/fallback/*</code> calls</li><li>Strips <code>?access_token=</code> from WS URI before forwarding</li></ul></div>
        <div class="card"><h3>Auth, OTP &amp; Messaging</h3><ul class="svc-list"><li>Constant-time <code>MessageDigest.isEqual()</code> on secrets &amp; OTP HMAC</li><li>Salted HMAC-SHA256 OTPs (5 attempts, 3 resends via Lua)</li><li><code>ROTATED:</code> sentinel triggers full session eviction on reuse</li><li>STOMP <code>SUBSCRIBE</code> verifies conversation participation in PG</li></ul></div>
      </div>

      <div class="callout danger">
        <strong>Known Production Checklist &amp; Trade-offs:</strong> Override all dev secrets in YAML/<code>.env.example</code>, restrict <code>CORS_ALLOWED_ORIGINS</code> &amp; <code>WEBSOCKET_ALLOWED_ORIGINS</code>, terminate TLS at edge, set <code>COOKIE_SECURE=true</code> and <code>APP_ENFORCE_HTTPS=true</code>, replace Cloudflare dummy Turnstile key (automatically blocked in <code>prod</code> profile). Note: Gateway <code>TokenBlacklistService</code> compares <code>issuedAtMillis &lt; revokedAtMillis</code> while <code>AUTH-SERVICE</code> uses <code>&lt;=</code>; align to <code>&lt;=</code> if sub-second token re-issuance becomes relevant.
      </div>
      ${footerHtml()}
    `;
  }

  function renderApi() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "API Documentation" }]);
    const services = ["ALL", "API-GATEWAY-SERVICE", "AUTH-SERVICE", "CORE-SERVICE", "NOTIFICATION-SERVICE"];
    contentEl.innerHTML = `
      <span class="eyebrow">REST &amp; WebSocket / STOMP Contracts</span>
      <h1>API Documentation</h1>
      <p class="lead">All <strong>23 business REST endpoints</strong> (routed via <code>http://localhost:7070</code> or Nginx <code>:8088</code>) plus STOMP WebSocket destinations extracted directly from controller annotations. Actuator endpoints (<code>/actuator/health|info|metrics|prometheus</code>) are exposed on all 5 services.</p>

      <div class="tabs" id="api-tabs">
        ${services.map((s, i) => `<button class="tab-btn ${i === 0 ? "active" : ""}" data-svc="${s}">${s === "ALL" ? "All Services (23)" : s}</button>`).join("")}
      </div>
      <div id="api-list"></div>

      <h2>WebSocket / STOMP Contract</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Command</th><th>Destination</th><th>Auth / Behavior</th></tr></thead>
          <tbody>
            ${D.stompDestinations.map((d) => `<tr><td><span class="method STOMP">${d.dir}</span></td><td><code>${esc(d.dest)}</code></td><td>${esc(d.note)}</td></tr>`).join("")}
          </tbody>
        </table>
      </div>
      <p>Notice: REST <code>POST /api/core/chat/messages</code> was intentionally removed — all messages flow through STOMP <code>/app/chat.send</code>.</p>
      ${footerHtml()}
    `;

    const listEl = document.getElementById("api-list");
    function draw(filter) {
      const items = filter === "ALL" ? D.endpoints : D.endpoints.filter((e) => e.service === filter);
      listEl.innerHTML = items.map((e) => `
        <details class="api-item">
          <summary>
            <span class="method ${e.method}">${e.method}</span>
            <code class="path">${esc(e.path)}</code>
            <span class="chip">${esc(e.auth)}</span>
            <span class="desc">${esc(e.summary)}</span>
          </summary>
          <div class="api-body">
            <div><strong>Service:</strong> <code>${esc(e.service)}</code></div>
            ${e.request ? `<div style="margin-top:8px"><strong>Request:</strong>${codeBlock("Payload / Headers", e.request)}</div>` : ""}
            <div style="margin-top:8px"><strong>Response:</strong>${codeBlock("Sample Response", e.response)}</div>
          </div>
        </details>
      `).join("");
      bindCopyButtons();
    }
    document.querySelectorAll("#api-tabs .tab-btn").forEach((b) => {
      b.addEventListener("click", () => {
        document.querySelectorAll("#api-tabs .tab-btn").forEach((x) => x.classList.remove("active"));
        b.classList.add("active");
        draw(b.dataset.svc);
      });
    });
    draw("ALL");
  }

  function renderInstall() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Installation" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Local &amp; Docker Setup</span>
      <h1>Installation &amp; Running Guide</h1>
      <p class="lead">Run all 12 infrastructure/observability containers plus all 5 Spring Boot microservices with one command on Windows, or fully containerized with Docker Compose.</p>

      <h2>Prerequisites</h2>
      <div class="badges" style="margin-bottom:16px">
        <span class="chip">JDK 21 (Eclipse Temurin / Oracle)</span>
        <span class="chip">Docker Desktop (Compose v2+)</span>
        <span class="chip">Maven Wrapper included (./mvnw)</span>
        <span class="chip">Postman (optional E2E)</span>
      </div>

      <h2>Option A: One-Command Startup (Windows PowerShell)</h2>
      ${codeBlock("PowerShell", `git clone ${D.repo.githubUrl}.git
cd distributed-chat-application
Copy-Item .env.example .env   # optional: customize dev credentials
.\\start-services.ps1         # starts Docker stack + Eureka + 4 services in parallel

# Headless background mode (logs saved to logs/<service>.log):
.\\start-services.ps1 -Background

# Stop services (add -IncludeDocker to stop containers too):
.\\stop-services.ps1 -IncludeDocker`)}

      <h2>Option B: Full Containerized Stack (Docker Compose Profile)</h2>
      ${codeBlock("Bash / PowerShell", `# Infrastructure + observability only (for running Java apps on host):
docker compose up -d

# Full stack INCLUDING all 5 Spring Boot microservices (multi-stage Dockerfiles):
docker compose --profile apps up -d --build

# Stop and remove containers (add -v to wipe database volumes):
docker compose --profile apps down`)}

      <h2>Option C: Manual Per-Service Startup Order</h2>
      ${codeBlock("Start in order after docker compose up -d", `1. EUREKA-SERVICE       (:8761)  -> ./mvnw spring-boot:run
2. API-GATEWAY-SERVICE  (:7070)  -> ./mvnw spring-boot:run
3. AUTH-SERVICE         (:8082)  -> ./mvnw spring-boot:run
4. CORE-SERVICE         (:8083)  -> ./mvnw spring-boot:run
5. NOTIFICATION-SERVICE (:8084)  -> ./mvnw spring-boot:run`)}

      <h2>Environment Variables Reference (<code>.env.example</code>)</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Variable(s)</th><th>Default / Placeholder</th><th>Applies To</th></tr></thead>
          <tbody>
            ${D.envVars.map((v) => `<tr><td><code>${esc(v.name)}</code></td><td><code>${esc(v.def)}</code></td><td>${esc(v.scope)}</td></tr>`).join("")}
          </tbody>
        </table>
      </div>

      <h2>Common Troubleshooting</h2>
      <div class="grid-2">
        <div class="card"><h3>401 Unauthorized</h3><p>Access JWT expires after <code>600s</code>. Re-login or call <code>POST /api/auth/refresh</code>. Ensure Redis is healthy (blacklist fails closed).</p></div>
        <div class="card"><h3>403 Direct Access Blocked</h3><p>Always call <code>:7070</code> (Gateway) or <code>:8088</code> (Nginx). Direct calls to <code>:8083</code> or <code>:8084</code> require <code>X-Gateway-Internal-Secret</code>.</p></div>
        <div class="card"><h3>Cassandra Startup Lag</h3><p><code>chat-cassandra</code> takes ~30–60s to become healthy. Wait for <code>docker compose ps</code> before starting <code>CORE-SERVICE</code>.</p></div>
        <div class="card"><h3>429 Too Many Requests</h3><p>Auth Lua rate limits are stored in Redis under <code>rl:tb:*</code>. Wait for <code>Retry-After</code> or flush dev Redis.</p></div>
      </div>
      ${footerHtml()}
    `;
    bindCopyButtons();
  }

  function renderTesting() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Testing" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">179 Automated Tests Verified</span>
      <h1>Testing Strategy &amp; Commands</h1>
      <p class="lead">All 5 microservices compile and pass unit/slice tests locally without requiring live PostgreSQL, Redis, Cassandra, or Kafka (using H2 PostgreSQL mode + Flyway, Mockito, MockMvc, and Reactor StepVerifier).</p>

      <div class="callout success">
        <strong>Verified Local Run (2026-12-17):</strong> <code>EUREKA-SERVICE</code> (4), <code>API-GATEWAY-SERVICE</code> (39), <code>AUTH-SERVICE</code> (56), <code>CORE-SERVICE</code> (53), <code>NOTIFICATION-SERVICE</code> (27) — <strong>179 passed, 0 failed, 0 errors, 0 skipped</strong>. Live Docker/E2E tests were <em>not</em> executed in this run because Docker Desktop daemon was stopped.
      </div>

      <h2>Run All Automated Tests</h2>
      ${codeBlock("PowerShell", `foreach ($svc in 'EUREKA-SERVICE','API-GATEWAY-SERVICE','AUTH-SERVICE','CORE-SERVICE','NOTIFICATION-SERVICE') {
  Push-Location $svc
  .\\mvnw.cmd test -B
  Pop-Location
}`)}
      ${codeBlock("Bash (macOS / Linux)", `for svc in EUREKA-SERVICE API-GATEWAY-SERVICE AUTH-SERVICE CORE-SERVICE NOTIFICATION-SERVICE; do
  (cd "$svc" && ./mvnw test -B) || exit 1
done`)}

      <h2>Automated Test Suites by Microservice</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Service</th><th>Count</th><th>Test Classes &amp; Focus</th></tr></thead>
          <tbody>
            ${D.microservices.map((s) => `<tr><td><a href="#service/${s.id}"><code>${esc(s.name)}</code></a></td><td><strong>${s.testing.testCount}</strong></td><td>${s.testing.classes.map((c) => `<code>${esc(c)}</code>`).join("<br/>")}</td></tr>`).join("")}
          </tbody>
        </table>
      </div>

      <h2>Manual End-to-End Testing (Postman + WebSocket STOMP)</h2>
      <p>Import <code>Chat_Application_Postman_Collection.json</code> and <code>Chat_Application_Local.postman_environment.json</code>. The 6-folder collection covers Gateway check, Captcha/OTP/JWT (Alice &amp; Bob), Conversations &amp; Cassandra history, Notifications, Password Reset &amp; Logout blacklisting, and Actuator/Prometheus health.</p>
      ${codeBlock("WebSocket STOMP Frame (ws://localhost:7070/ws-chat?access_token=<JWT>)", `SUBSCRIBE destinations:
  /topic/conversations/{{conversationId}}
  /topic/conversations/{{conversationId}}/receipts
  /user/queue/messages
  /user/queue/message-sent
  /user/queue/errors

SEND destination: /app/chat.send
{
  "conversationId": "{{conversationId}}",
  "recipientId": "{{bobUserId}}",
  "recipientEmail": "bob@example.com",
  "content": "Hey Bob! Real-time message via API Gateway STOMP.",
  "idempotencyKey": "cli-uuid-001"
}`)}
      ${footerHtml()}
    `;
    bindCopyButtons();
  }

  function renderDeployment() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Deployment & Observability" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">DevOps · CI/CD · Observability</span>
      <h1>Deployment &amp; Observability</h1>
      <p class="lead">Every microservice ships with a multi-stage Alpine Dockerfile (non-root <code>appuser</code>, container-aware JVM flags, <code>/actuator/health</code> probe) and GitHub Actions CI/CD workflows.</p>

      <h2>GitHub Actions Workflows</h2>
      <div class="grid-2">
        <div class="card"><h3><code>.github/workflows/ci.yml</code></h3><p>Matrix builds and tests all 5 microservices on Java 21 (Temurin) with Maven caching, validates <code>docker-compose.yml</code> (default &amp; <code>--profile apps</code>), and syntax-checks <code>docs/js/*.js</code>.</p></div>
        <div class="card"><h3><code>.github/workflows/pages.yml</code></h3><p>Automatically publishes <code>docs/</code> to GitHub Pages on pushes to <code>main</code> (zero build step via <code>.nojekyll</code>).</p></div>
      </div>

      <h2>Observability Stack &amp; Dashboards</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Tool</th><th>URL</th><th>Configuration</th></tr></thead>
          <tbody>
            <tr><td><strong>Grafana 11.5.2</strong></td><td><code>http://localhost:3000</code></td><td>Pre-provisioned datasources + 2 dashboards: <em>Chat Platform Overview</em> &amp; <em>Microservices Health and Logs</em></td></tr>
            <tr><td><strong>Prometheus 3.2.1</strong></td><td><code>http://localhost:9090</code></td><td>15s scrape across all 5 services + OTel Collector (<code>:8889</code>)</td></tr>
            <tr><td><strong>Tempo 2.7.1</strong></td><td><code>http://localhost:3200</code></td><td>W3C traces + <code>metrics_generator</code> (span-metrics &amp; service graph)</td></tr>
            <tr><td><strong>Loki 3.4.2</strong></td><td><code>http://localhost:3100</code></td><td>OTLP log ingestion with <code>TraceID</code> derived field back to Tempo</td></tr>
            <tr><td><strong>OTel Collector 0.120.0</strong></td><td><code>4317 gRPC / 4318 HTTP</code></td><td>Batches traces → Tempo, logs → Loki, metrics → Prometheus</td></tr>
          </tbody>
        </table>
      </div>

      <h2>Pre-Configured Prometheus Alert Rules</h2>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Alert</th><th>Condition</th><th>For</th><th>Severity</th></tr></thead>
          <tbody>
            ${D.alerts.map((a) => `<tr><td><code>${esc(a.name)}</code></td><td><code>${esc(a.expr)}</code></td><td>${esc(a.for)}</td><td><span class="chip ${a.sev === "critical" ? "rose" : "amber"}">${a.sev}</span></td></tr>`).join("")}
          </tbody>
        </table>
      </div>
      ${footerHtml()}
    `;
  }

  function renderContributing() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "Contributing" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Open-Source Guidelines</span>
      <h1>Contributing &amp; License</h1>
      <p class="lead">This repository is licensed under the <strong>MIT License</strong> and is strictly backend-only. All pull requests are verified by GitHub Actions CI across all 5 services.</p>
      <div class="grid-2">
        <div class="card">
          <h3>Contribution Standards</h3>
          <ul class="svc-list" style="font-size:0.86rem;gap:6px">
            <li>Java 21, constructor injection, DTO validation, centralized exception advice</li>
            <li>Flyway migrations for every schema change (<code>ddl-auto: validate</code>)</li>
            <li>Constant-time secret comparisons and zero committed credentials</li>
            <li>Keep <code>docs/js/data.js</code> and <code>README.md</code> aligned with source changes</li>
            <li>No frontend code or IDE state committed to this repository</li>
          </ul>
        </div>
        <div class="card">
          <h3>Repository Files</h3>
          <ul class="svc-list" style="font-size:0.86rem;gap:6px">
            <li><code>CONTRIBUTING.md</code> — workflow, commit style, PR checklist</li>
            <li><code>SECURITY.md</code> — vulnerability disclosure &amp; prod checklist</li>
            <li><code>LICENSE</code> — MIT License (2026 Ashutosh Salunkhe)</li>
            <li><code>.github/ISSUE_TEMPLATE/</code> — bug &amp; feature forms</li>
            <li><code>.github/pull_request_template.md</code> — verification template</li>
          </ul>
        </div>
      </div>
      ${codeBlock("Quick Contribution Workflow", `git checkout -b feat/your-improvement
# Make changes, add unit/slice tests, run ./mvnw test in affected service(s)
git commit -m "feat(core): describe your change"
git push origin feat/your-improvement`)}
      ${footerHtml()}
    `;
    bindCopyButtons();
  }

  function render3D() {
    setBreadcrumbs([{ label: "Home", href: "#home" }, { label: "3D Explorer" }]);
    contentEl.innerHTML = `
      <span class="eyebrow">Optional 3D Exploration (Three.js)</span>
      <h1>3D Distributed Architecture Explorer</h1>
      <p class="lead">Lazy-loaded WebGL visualization showing microservices, infrastructure engines, and animated inter-service traffic. Automatically falls back to an interactive 2D canvas if offline, WebGL is unavailable, or reduced motion is preferred.</p>
      <div id="mount-3d"></div>
      ${footerHtml()}
    `;
    const ctrl = window.Arch3D.mount(document.getElementById("mount-3d"));
    activeDestroyables.push(ctrl);
  }

  /* ============================= ROUTER ============================= */
  function route() {
    cleanupActive();
    closeMobileSidebar();
    const raw = (window.location.hash || "#home").replace(/^#/, "");
    const key = raw || "home";
    highlightNav(key);

    if (key === "home") renderHome();
    else if (key === "architecture") renderArchitecture();
    else if (key === "microservices") renderMicroservices();
    else if (key.startsWith("service/")) renderServiceDetail(key.split("/")[1]);
    else if (key === "flow") renderFlow();
    else if (key === "messaging") renderMessaging();
    else if (key === "database") renderDatabase();
    else if (key === "security") renderSecurity();
    else if (key === "api") renderApi();
    else if (key === "install") renderInstall();
    else if (key === "testing") renderTesting();
    else if (key === "deployment") renderDeployment();
    else if (key === "contributing") renderContributing();
    else if (key === "explorer-3d") render3D();
    else renderHome();

    window.scrollTo({ top: 0, behavior: "auto" });
  }

  /* ============================= SEARCH ============================= */
  const searchIndex = [
    ...D.microservices.map((s) => ({ title: s.name, meta: `Microservice · :${s.port}`, href: `#service/${s.id}` })),
    ...D.endpoints.map((e) => ({ title: `${e.method} ${e.path}`, meta: e.service, href: "#api" })),
    { title: "Interactive Request Flow", meta: "Animated Simulator", href: "#flow" },
    { title: "Kafka Partitions & DLT Lab", meta: "Distributed Messaging", href: "#messaging" },
    { title: "Redis Keyspace Simulator", meta: "Blacklist / OTP / Sessions", href: "#messaging" },
    { title: "Cassandra Partition Explorer", meta: "chat_core.messages_by_conversation", href: "#database" },
    { title: "WebSocket / STOMP Frames", meta: "/ws-chat & /app/chat.send", href: "#messaging" },
    { title: "3D Architecture Explorer", meta: "Three.js WebGL", href: "#explorer-3d" },
    { title: "Installation & Docker Compose", meta: "Setup Guide", href: "#install" },
    { title: "Testing Commands (179 tests)", meta: "Unit & Slice Suites", href: "#testing" },
    { title: "Security & JWT Contract", meta: "Zero-Trust Chain", href: "#security" },
    { title: "Grafana / Prometheus / Tempo / Loki", meta: "Observability", href: "#deployment" },
  ];

  searchInput.addEventListener("input", () => {
    const q = searchInput.value.trim().toLowerCase();
    if (!q) { searchResults.classList.remove("open"); return; }
    const hits = searchIndex.filter((it) => (it.title + " " + it.meta).toLowerCase().includes(q)).slice(0, 8);
    searchResults.innerHTML = hits.length
      ? hits.map((h) => `<a class="search-item" href="${h.href}"><span>${esc(h.title)}</span><small>${esc(h.meta)}</small></a>`).join("")
      : `<div class="search-item" style="color:var(--text-dim)">No matches for "${esc(q)}"</div>`;
    searchResults.classList.add("open");
  });
  searchResults.addEventListener("click", () => { searchResults.classList.remove("open"); searchInput.value = ""; });
  document.addEventListener("click", (ev) => {
    if (!ev.target.closest(".search-wrap")) searchResults.classList.remove("open");
  });

  /* ============================= MOBILE DRAWER ============================= */
  document.getElementById("menu-toggle").addEventListener("click", () => {
    sidebarEl.classList.toggle("open");
    backdropEl.classList.toggle("open");
  });
  backdropEl.addEventListener("click", closeMobileSidebar);

  window.addEventListener("hashchange", route);
  route();
})();
