/* ============================================================================
   Interactive Distributed Systems Scenario Labs
   Kafka Partitions & Fan-out · Multi-Instance · Redis · Cassandra · STOMP
   ============================================================================ */

(function () {
  function hashKey(str, mod) {
    let h = 0;
    for (let i = 0; i < str.length; i++) {
      h = (h * 31 + str.charCodeAt(i)) >>> 0;
    }
    return h % mod;
  }

  function escapeHtml(s) {
    return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  /* ---- 1. Kafka Partition & Fan-out vs Competing Consumer Lab ---- */
  function mountKafkaLab(root) {
    const partitions = [[], [], []];
    const dlt = [];
    let seq = 1;
    let notifCursor = 0;

    root.innerHTML = `
      <div class="lab-box">
        <div class="lab-controls">
          <select class="lab-input" data-k="conv" aria-label="Conversation partition key">
            <option value="conv-alice-bob">key: conv-alice-bob</option>
            <option value="conv-carol-dave">key: conv-carol-dave</option>
            <option value="conv-alice-eve">key: conv-alice-eve</option>
            <option value="conv-bob-frank">key: conv-bob-frank</option>
          </select>
          <input class="lab-input" data-k="body" value="Hey! Sync check" maxlength="40" aria-label="Message body" />
          <button class="btn btn-primary btn-sm" data-k="send">Produce to chat-messages</button>
          <button class="btn btn-secondary btn-sm" data-k="poison">Simulate Poison Pill → .DLT</button>
          <button class="btn btn-ghost btn-sm" data-k="reset">Reset</button>
        </div>
        <div style="font-size:0.78rem;color:var(--text-muted);margin-bottom:8px">
          <strong>Keyed Ordering Guarantee:</strong> Partition = <code>hash(conversationId) % 3</code>. Messages sharing the same <code>conversationId</code> always land on the same partition and preserve order <em>within that partition</em> (no global cross-partition ordering is claimed).
        </div>
        <div class="partition-grid" data-k="lanes"></div>
        <div class="grid-2" style="margin-top:14px">
          <div class="card" style="padding:12px 14px">
            <div style="font-family:var(--font-mono);font-size:0.72rem;color:var(--emerald);font-weight:700;margin-bottom:6px">BROADCAST FAN-OUT (CORE-SERVICE)</div>
            <div style="font-size:0.8rem;color:var(--text-muted)" data-k="coreLog">Waiting for events… Each replica uses <code>core-service-ws-fanout-&lt;UUID&gt;</code> so EVERY instance receives every event.</div>
          </div>
          <div class="card" style="padding:12px 14px">
            <div style="font-family:var(--font-mono);font-size:0.72rem;color:var(--amber);font-weight:700;margin-bottom:6px">COMPETING GROUP (notification-service-group)</div>
            <div style="font-size:0.8rem;color:var(--text-muted)" data-k="notifLog">Waiting for events… Only ONE replica in the group processes each message (prevents duplicate emails).</div>
          </div>
        </div>
        <div data-k="dltBox" style="margin-top:12px"></div>
      </div>
    `;

    const convSel = root.querySelector('[data-k="conv"]');
    const bodyIn = root.querySelector('[data-k="body"]');
    const lanesEl = root.querySelector('[data-k="lanes"]');
    const coreLog = root.querySelector('[data-k="coreLog"]');
    const notifLog = root.querySelector('[data-k="notifLog"]');
    const dltBox = root.querySelector('[data-k="dltBox"]');

    function render() {
      lanesEl.innerHTML = partitions.map((items, idx) => `
        <div class="partition-lane">
          <header><span>Partition ${idx}</span><span>next offset: ${items.length}</span></header>
          ${items.length === 0 ? `<div style="font-size:0.74rem;color:var(--text-dim)">Empty</div>` :
            items.slice(-5).map((m) => `<div class="msg-pill"><span>#${m.offset} ${escapeHtml(m.key.replace("conv-", ""))}</span><span>${escapeHtml(m.text)}</span></div>`).join("")}
        </div>
      `).join("");

      dltBox.innerHTML = dlt.length
        ? `<div class="partition-lane" style="border-color:rgba(251,113,133,0.4)"><header style="color:var(--rose)"><span>chat-messages.DLT (3 attempts, 1s→2s→4s backoff exhausted)</span><span>${dlt.length} dead-letter</span></header>${dlt.slice(-3).map((d) => `<div class="msg-pill dlt"><span>P${d.p} · ${escapeHtml(d.key)}</span><span>${escapeHtml(d.reason)}</span></div>`).join("")}</div>`
        : "";
    }

    root.querySelector('[data-k="send"]').addEventListener("click", () => {
      const key = convSel.value;
      const p = hashKey(key, 3);
      const offset = partitions[p].length;
      const text = (bodyIn.value.trim() || `msg-${seq}`).slice(0, 18);
      partitions[p].push({ offset, key, text });
      const notifWorker = notifCursor++ % 2 === 0 ? "NOTIF-1" : "NOTIF-2";
      coreLog.innerHTML = `Message <code>#${seq}</code> (P${p}, offset ${offset}) delivered to <strong>ALL</strong> replicas: <code>CORE-A</code>, <code>CORE-B</code>, <code>CORE-C</code>.`;
      notifLog.innerHTML = `Message <code>#${seq}</code> (P${p}, offset ${offset}) claimed by <strong>${notifWorker}</strong> only (stable group, DB dedupe on <code>message_id</code>).`;
      seq++;
      render();
    });

    root.querySelector('[data-k="poison"]').addEventListener("click", () => {
      const key = convSel.value;
      const p = hashKey(key, 3);
      dlt.push({ p, key, reason: "Invalid email / SMTP timeout -> raw bytes preserved" });
      notifLog.innerHTML = `Poison pill on <code>P${p}</code> routed to <code>chat-messages.DLT</code> via <code>DeadLetterPublishingRecoverer</code> + <code>DelegatingByTypeSerializer</code>.`;
      render();
    });

    root.querySelector('[data-k="reset"]').addEventListener("click", () => {
      partitions.forEach((arr) => (arr.length = 0));
      dlt.length = 0;
      seq = 1;
      coreLog.innerHTML = "Waiting for events…";
      notifLog.innerHTML = "Waiting for events…";
      render();
    });

    render();
  }

  /* ---- 2. Multi-Instance Horizontal Scaling Lab ---- */
  function mountMultiInstanceLab(root) {
    const alive = { A: true, B: true, C: true };
    root.innerHTML = `
      <div class="lab-box">
        <div class="lab-controls">
          <button class="btn btn-primary btn-sm" data-m="send">Alice (on A) → Send to Bob (B) &amp; Monitor (C)</button>
          <button class="btn btn-secondary btn-sm" data-m="toggleB">Toggle CORE-B Online/Down</button>
          <button class="btn btn-secondary btn-sm" data-m="toggleC">Toggle CORE-C Online/Down</button>
        </div>
        <div class="grid-3" data-m="grid"></div>
        <div class="callout" style="margin-top:14px;margin-bottom:0" data-m="status">
          <strong>Key architectural fact:</strong> This repository does <em>not</em> store <code>USER_ID → SERVER_INSTANCE_ID</code> in Redis. Instead, every <code>CORE-SERVICE</code> instance subscribes to Kafka with its own random UUID group so no sticky sessions are required.
        </div>
      </div>
    `;

    const grid = root.querySelector('[data-m="grid"]');
    const status = root.querySelector('[data-m="status"]');

    function render(highlight = false) {
      const meta = {
        A: { user: "Alice (Sender)", port: "8083", group: "ws-fanout-a4f1…" },
        B: { user: "Bob (Recipient)", port: "8086*", group: "ws-fanout-8c2e…" },
        C: { user: "Alice 2nd Tab", port: "8087*", group: "ws-fanout-f91b…" },
      };
      grid.innerHTML = ["A", "B", "C"].map((id) => {
        const up = alive[id];
        return `
          <div class="card" style="padding:14px;border-color:${!up ? "rgba(251,113,133,0.45)" : highlight ? "rgba(52,211,153,0.6)" : "var(--border)"};opacity:${up ? 1 : 0.6}">
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px">
              <strong style="font-family:var(--font-mono);font-size:0.86rem">CORE-SERVICE ${id}</strong>
              <span class="chip ${up ? "emerald" : "rose"}">${up ? "UP" : "DOWN"}</span>
            </div>
            <div style="font-size:0.78rem;color:var(--text-muted)">Port: <code>:${meta[id].port}</code></div>
            <div style="font-size:0.78rem;color:var(--text-muted)">Local WS: <strong>${meta[id].user}</strong></div>
            <div style="font-size:0.74rem;color:var(--text-dim);font-family:var(--font-mono);margin-top:4px">${meta[id].group}</div>
            ${highlight ? `<div style="margin-top:8px;font-size:0.76rem;color:${up ? "var(--emerald)" : "var(--rose)"}">${up ? "✓ Received Kafka event → pushed to local STOMP client" : "✗ Offline — client reconnects to healthy instance & fetches Cassandra history"}</div>` : ""}
          </div>
        `;
      }).join("");
    }

    root.querySelector('[data-m="send"]').addEventListener("click", () => {
      render(true);
      const down = ["B", "C"].filter((x) => !alive[x]);
      status.innerHTML = down.length
        ? `<strong>Partial outage handled:</strong> Message persisted in Cassandra + PG. Live replicas received Kafka event immediately. Disconnected clients on <code>CORE-${down.join(", CORE-")}</code> load missed messages via <code>GET /conversations/{id}/messages</code> after reconnecting.`
        : `<strong>Zero sticky sessions:</strong> Kafka delivered the event to all 3 independent UUID consumer groups. <code>CORE-B</code> pushed to Bob's socket; <code>CORE-C</code> synced Alice's second tab.`;
    });
    root.querySelector('[data-m="toggleB"]').addEventListener("click", () => { alive.B = !alive.B; render(false); });
    root.querySelector('[data-m="toggleC"]').addEventListener("click", () => { alive.C = !alive.C; render(false); });
    render(false);
  }

  /* ---- 3. Redis Keyspace Lifecycle Simulator ---- */
  function mountRedisLab(root) {
    const store = new Map();
    let logMsg = "Click any lifecycle step to inspect exact Redis keys created and deleted by AUTH-SERVICE & API-GATEWAY-SERVICE.";

    root.innerHTML = `
      <div class="lab-box">
        <div class="lab-controls">
          <button class="btn btn-secondary btn-sm" data-r="captcha">1. Turnstile Token</button>
          <button class="btn btn-secondary btn-sm" data-r="otp">2. Stage Register + OTP</button>
          <button class="btn btn-primary btn-sm" data-r="login">3. Login Session</button>
          <button class="btn btn-secondary btn-sm" data-r="refresh">4. Rotate Refresh</button>
          <button class="btn btn-secondary btn-sm" data-r="reuse">5. Simulate Reuse Attack</button>
          <button class="btn btn-secondary btn-sm" data-r="logout">6. Logout (Blacklist JTI)</button>
          <button class="btn btn-ghost btn-sm" data-r="clear">Flush</button>
        </div>
        <div style="font-size:0.82rem;color:var(--text-muted);margin-bottom:10px" data-r="log">${logMsg}</div>
        <div class="table-wrap" style="margin:0">
          <table>
            <thead><tr><th>Redis Key</th><th>Value (Sample)</th><th>TTL</th></tr></thead>
            <tbody data-r="rows"></tbody>
          </table>
        </div>
      </div>
    `;

    const rowsEl = root.querySelector('[data-r="rows"]');
    const logEl = root.querySelector('[data-r="log"]');

    function render() {
      logEl.innerHTML = logMsg;
      if (store.size === 0) {
        rowsEl.innerHTML = `<tr><td colspan="3" style="color:var(--text-dim);text-align:center">Redis keyspace empty (simulated)</td></tr>`;
        return;
      }
      rowsEl.innerHTML = Array.from(store.entries()).map(([k, v]) =>
        `<tr><td><code>${escapeHtml(k)}</code></td><td><code>${escapeHtml(v.val)}</code></td><td>${escapeHtml(v.ttl)}</td></tr>`
      ).join("");
    }

    root.querySelector('[data-r="captcha"]').addEventListener("click", () => {
      store.set("registration_token:9f2a…", { val: "Verified", ttl: "300s" });
      logMsg = "Single-use token written after Cloudflare Turnstile verification; consumed via atomic <code>getAndDelete()</code>.";
      render();
    });
    root.querySelector('[data-r="otp"]').addEventListener("click", () => {
      store.delete("registration_token:9f2a…");
      store.set("pending_registration:a1b4…", { val: '{"email":"alice@…","passwordHash":"$2a$…"}', ttl: "360s" });
      store.set("otp:alice@example.com:code", { val: "uuid-salt:HMAC_SHA256(salt:otp)", ttl: "300s" });
      store.set("otp:alice@example.com:attempts", { val: "0 (max 5 via Lua)", ttl: "300s" });
      store.set("otp:alice@example.com:resends", { val: "1 (max 3 via Lua)", ttl: "600s" });
      logMsg = "Pending registration & salted HMAC-SHA256 OTP stored via Redis pipeline + atomic Lua resend gate.";
      render();
    });
    root.querySelector('[data-r="login"]').addEventListener("click", () => {
      store.delete("pending_registration:a1b4…");
      store.delete("otp:alice@example.com:code");
      store.delete("otp:alice@example.com:attempts");
      store.set("session:sid-101", { val: '{"userId":"u-1","refreshToken":"sha256-r1"}', ttl: "30d max" });
      store.set("refresh:sha256-r1", { val: "sid-101", ttl: "7d" });
      store.set("user_sessions:u-1", { val: "SET {sid-101}", ttl: "30d" });
      logMsg = "Pipelined session creation after evicting any stale sessions for <code>u-1</code>.";
      render();
    });
    root.querySelector('[data-r="refresh"]').addEventListener("click", () => {
      store.set("refresh:sha256-r1", { val: "ROTATED:sid-101", ttl: "remaining" });
      store.set("refresh:sha256-r2", { val: "sid-101", ttl: "7d (capped)" });
      store.set("session:sid-101", { val: '{"refreshToken":"sha256-r2","previousToken":"sha256-r1"}', ttl: "30d max" });
      logMsg = "Refresh cookie rotated. Old hash stays as <code>ROTATED:sid-101</code> sentinel to detect replay/theft.";
      render();
    });
    root.querySelector('[data-r="reuse"]').addEventListener("click", () => {
      store.delete("session:sid-101");
      store.delete("refresh:sha256-r1");
      store.delete("refresh:sha256-r2");
      store.delete("user_sessions:u-1");
      store.set("revoked:user:u-1", { val: String(Date.now()), ttl: "600s" });
      logMsg = "<strong>Reuse attack detected!</strong> Old <code>ROTATED:</code> token presented → evicted all sessions &amp; set <code>revoked:user:u-1</code>. Gateway immediately rejects pre-revocation JWTs (fail-closed).";
      render();
    });
    root.querySelector('[data-r="logout"]').addEventListener("click", () => {
      store.delete("session:sid-101");
      store.delete("refresh:sha256-r2");
      store.delete("user_sessions:u-1");
      store.set("blacklist:jti:jti-88f1", { val: "1", ttl: "remaining JWT TTL" });
      logMsg = "Access token JTI blacklisted for its remaining lifetime; session and refresh keys removed.";
      render();
    });
    root.querySelector('[data-r="clear"]').addEventListener("click", () => {
      store.clear();
      logMsg = "Simulated Redis keyspace cleared.";
      render();
    });
    render();
  }

  /* ---- 4. Cassandra Partition & Clustering Explorer ---- */
  function mountCassandraLab(root) {
    const sample = [
      { conv: "conv-101", sentAt: "2026-12-17T10:01:02.120Z", msgId: "m-001", text: "Hey Bob!", status: "READ" },
      { conv: "conv-101", sentAt: "2026-12-17T10:01:08.450Z", msgId: "m-002", text: "Hi Alice, ready?", status: "READ" },
      { conv: "conv-101", sentAt: "2026-12-17T10:02:00.015Z", msgId: "m-003", text: "Deploying CORE v2", status: "SENT" },
      { conv: "conv-204", sentAt: "2026-12-17T10:00:11.004Z", msgId: "m-004", text: "Kafka looks green", status: "READ" },
      { conv: "conv-204", sentAt: "2026-12-17T10:03:19.890Z", msgId: "m-005", text: "P95 < 18ms", status: "SENT" },
    ];
    let limit = 2;

    root.innerHTML = `
      <div class="lab-box">
        <div class="lab-controls">
          <select class="lab-input" data-c="conv" aria-label="Select conversation partition">
            <option value="conv-101">Partition: conv-101</option>
            <option value="conv-204">Partition: conv-204</option>
          </select>
          <select class="lab-input" data-c="limit" aria-label="Page limit">
            <option value="2" selected>LIMIT 2 (reverse scan)</option>
            <option value="5">LIMIT 5 (full demo)</option>
          </select>
          <button class="btn btn-primary btn-sm" data-c="append">Append New Row</button>
        </div>
        <div class="code-block" style="margin-top:0">
          <div class="code-header"><span data-c="cql">SELECT * FROM chat_core.messages_by_conversation WHERE conversation_id = 'conv-101' ORDER BY sent_at DESC LIMIT 2;</span></div>
        </div>
        <div class="table-wrap" style="margin:0">
          <table>
            <thead><tr><th>Partition Key</th><th>sent_at (ASC on disk)</th><th>message_id</th><th>Content</th><th>Status</th></tr></thead>
            <tbody data-c="rows"></tbody>
          </table>
        </div>
        <p style="font-size:0.78rem;margin:10px 0 0;color:var(--text-dim)">
          Query executes a reverse partition slice (<code>ORDER BY sent_at DESC LIMIT ?</code>), then <code>ChatService</code> reverses the list in memory to return chronological <strong>ASC</strong> order to the caller.
        </p>
      </div>
    `;

    const convSel = root.querySelector('[data-c="conv"]');
    const limitSel = root.querySelector('[data-c="limit"]');
    const cqlEl = root.querySelector('[data-c="cql"]');
    const rowsEl = root.querySelector('[data-c="rows"]');

    function render() {
      const conv = convSel.value;
      limit = parseInt(limitSel.value, 10) || 2;
      cqlEl.textContent = `SELECT * FROM chat_core.messages_by_conversation WHERE conversation_id = '${conv}' ORDER BY sent_at DESC LIMIT ${limit};`;
      const desc = sample.filter((r) => r.conv === conv).slice().reverse().slice(0, limit);
      const asc = desc.slice().reverse();
      rowsEl.innerHTML = asc.map((r) => `
        <tr>
          <td><code>${r.conv}</code></td>
          <td><code>${r.sentAt}</code></td>
          <td><code>${r.msgId}</code></td>
          <td>${escapeHtml(r.text)}</td>
          <td><span class="chip ${r.status === "READ" ? "emerald" : "cyan"}">${r.status}</span></td>
        </tr>
      `).join("");
    }

    root.querySelector('[data-c="append"]').addEventListener("click", () => {
      const conv = convSel.value;
      sample.push({
        conv,
        sentAt: new Date().toISOString(),
        msgId: `m-${String(sample.length + 1).padStart(3, "0")}`,
        text: `Live append #${sample.length + 1}`,
        status: "SENT",
      });
      render();
    });
    convSel.addEventListener("change", render);
    limitSel.addEventListener("change", render);
    render();
  }

  /* ---- 5. WebSocket / STOMP Frame Lifecycle ---- */
  function mountStompLab(root) {
    const frames = [
      { title: "1. HTTP Upgrade Handshake", dir: "CLIENT → GATEWAY → CORE", frame: "GET /ws-chat?access_token=<jwt> HTTP/1.1\nUpgrade: websocket\nConnection: Upgrade\n\n# Gateway validates JWT + Redis blacklist, strips ?access_token,\n# injects X-Gateway-Internal-Secret + X-User-Id + X-User-Email." },
      { title: "2. STOMP CONNECT", dir: "CLIENT → CORE", frame: "CONNECT\naccept-version:1.2\nheart-beat:10000,10000\n\n# StompConnectAuthInterceptor ignores client identity headers;\n# promotes trusted handshake session attribute -> Principal." },
      { title: "3. STOMP SUBSCRIBE (ACL Enforced)", dir: "CLIENT → CORE", frame: "SUBSCRIBE\nid:sub-0\ndestination:/topic/conversations/8a4c...\n\n# Queries ConversationRepository.findById(uuid) -> verifies participant.\n# Non-participants receive MessageDeliveryException." },
      { title: "4. STOMP SEND", dir: "CLIENT → CORE", frame: "SEND\ndestination:/app/chat.send\ncontent-type:application/json\n\n{\"conversationId\":\"8a4c...\",\"recipientId\":\"u-bob\",\n \"recipientEmail\":\"bob@example.com\",\"content\":\"Hello!\",\n \"idempotencyKey\":\"cli-uuid-01\"}" },
      { title: "5. STOMP MESSAGE (Ack & Fan-out)", dir: "CORE → CLIENTS", frame: "MESSAGE\ndestination:/user/queue/message-sent   # Sender ACK (immediate)\ndestination:/topic/conversations/8a4c... # After Kafka fan-out\ndestination:/user/queue/messages         # Recipient personal queue" },
      { title: "6. STOMP DISCONNECT", dir: "CLIENT → CORE", frame: "DISCONNECT\nreceipt:77\n\n# In-memory broker tears down subscriptions cleanly.\n# Missed messages are retrieved from Cassandra via REST history." },
    ];
    let idx = 0;

    root.innerHTML = `
      <div class="lab-box">
        <div class="lab-controls" data-s="tabs"></div>
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px">
          <strong data-s="title" style="font-size:0.9rem"></strong>
          <span class="chip violet" data-s="dir"></span>
        </div>
        <div class="code-block" style="margin:0"><pre data-s="frame"></pre></div>
      </div>
    `;

    const tabs = root.querySelector('[data-s="tabs"]');
    const title = root.querySelector('[data-s="title"]');
    const dir = root.querySelector('[data-s="dir"]');
    const frame = root.querySelector('[data-s="frame"]');

    function render() {
      tabs.innerHTML = frames.map((f, i) =>
        `<button class="btn ${i === idx ? "btn-primary" : "btn-secondary"} btn-sm" data-idx="${i}">${f.title.split(".")[0]}</button>`
      ).join("");
      tabs.querySelectorAll("button").forEach((b) => b.addEventListener("click", () => {
        idx = parseInt(b.dataset.idx, 10);
        render();
      }));
      title.textContent = frames[idx].title;
      dir.textContent = frames[idx].dir;
      frame.textContent = frames[idx].frame;
    }
    render();
  }

  window.ScenarioVisualizers = {
    mountKafkaLab,
    mountMultiInstanceLab,
    mountRedisLab,
    mountCassandraLab,
    mountStompLab,
  };
})();
