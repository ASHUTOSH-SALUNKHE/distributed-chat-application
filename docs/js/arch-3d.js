/* ============================================================================
   Lazy-Loaded Three.js 3D Architecture Explorer
   Falls back gracefully to an interactive 2D Canvas projection when offline,
   WebGL unavailable, or prefers-reduced-motion is enabled.
   ============================================================================ */

(function () {
  const NODES_3D = [
    { id: "client", label: "Client (REST/WS)", port: "External", pos: [-6.6, 0.2, 0.2], color: 0x38bdf8, hex: "#38bdf8", role: "External client issuing JWT REST requests & STOMP frames." },
    { id: "nginx", label: "Nginx LB", port: ":8088", pos: [-4.6, 0.2, 0.2], color: 0x94a3b8, hex: "#94a3b8", role: "Reverse proxy with 30r/s rate limiting & WS Upgrade timeouts." },
    { id: "gateway", label: "API-GATEWAY", port: ":7070", pos: [-2.4, 0.3, 0.0], color: 0x38bdf8, hex: "#38bdf8", role: "Reactive WebFlux gateway: JWT, Redis blacklist, Resilience4j." },
    { id: "eureka", label: "EUREKA-SERVICE", port: ":8761", pos: [-2.4, 2.8, -0.6], color: 0x818cf8, hex: "#818cf8", role: "Service registry protected with HTTP Basic Auth." },
    { id: "auth", label: "AUTH-SERVICE", port: ":8082", pos: [0.3, 2.3, -1.6], color: 0x60a5fa, hex: "#60a5fa", role: "Turnstile, HMAC OTP, BCrypt, JWT, refresh rotation." },
    { id: "coreA", label: "CORE-SERVICE A", port: ":8083", pos: [0.3, 0.3, -1.3], color: 0x34d399, hex: "#34d399", role: "Primary chat engine, STOMP broker, Kafka UUID fan-out." },
    { id: "coreB", label: "CORE-SERVICE B", port: ":8086*", pos: [0.3, 0.3, 1.8], color: 0x2dd4bf, hex: "#2dd4bf", role: "Replica instance consuming all Kafka events independently." },
    { id: "notif", label: "NOTIFICATION", port: ":8084", pos: [0.3, -2.0, 0.2], color: 0xfbbf24, hex: "#fbbf24", role: "Competing consumer group emailing chat alerts + .DLT." },
    { id: "redis", label: "Redis 7.4", port: ":6379", pos: [3.2, 2.5, -1.5], color: 0xfb7185, hex: "#fb7185", role: "Blacklist, revocation timestamps, OTP, sessions, Lua buckets." },
    { id: "postgres", label: "PostgreSQL 16.8", port: ":5433", pos: [3.2, 1.0, 1.7], color: 0x60a5fa, hex: "#60a5fa", role: "3 isolated DBs (auth, core, notification) + Flyway." },
    { id: "kafka", label: "Kafka KRaft (3p)", port: ":9092", pos: [3.3, -0.4, -0.2], color: 0xa78bfa, hex: "#a78bfa", role: "chat-messages, chat-read-receipts & .DLT topics." },
    { id: "cassandra", label: "Cassandra 4.1.8", port: ":9042", pos: [3.2, -1.9, -1.7], color: 0x2dd4bf, hex: "#2dd4bf", role: "chat_core.messages_by_conversation wide-column store." },
    { id: "mailpit", label: "Mailpit SMTP", port: ":1025", pos: [3.2, -2.3, 1.6], color: 0xfbbf24, hex: "#fbbf24", role: "Local SMTP capture + Web Inbox (:8025)." },
  ];

  const EDGES_3D = [
    ["client", "nginx"], ["nginx", "gateway"], ["gateway", "eureka"], ["gateway", "redis"],
    ["gateway", "auth"], ["gateway", "coreA"], ["gateway", "notif"],
    ["auth", "redis"], ["auth", "postgres"], ["auth", "mailpit"],
    ["coreA", "postgres"], ["coreA", "cassandra"], ["coreA", "kafka"],
    ["kafka", "coreA"], ["kafka", "coreB"], ["kafka", "notif"],
    ["notif", "postgres"], ["notif", "mailpit"],
  ];

  function loadThreeScript() {
    if (window.THREE) return Promise.resolve(window.THREE);
    return new Promise((resolve, reject) => {
      const s = document.createElement("script");
      s.src = "https://cdn.jsdelivr.net/npm/three@0.160.0/build/three.min.js";
      s.async = true;
      s.onload = () => (window.THREE ? resolve(window.THREE) : reject(new Error("THREE missing")));
      s.onerror = () => reject(new Error("CDN unavailable"));
      document.head.appendChild(s);
    });
  }

  function mount2DFallback(container, reason) {
    container.innerHTML = `
      <div style="height:100%;display:flex;flex-direction:column;padding:16px;gap:10px">
        <div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px">
          <span class="chip amber">2D Interactive Fallback (${reason})</span>
          <a href="#flow" class="btn btn-secondary btn-sm">Open Full 2D Simulator</a>
        </div>
        <canvas style="flex:1;width:100%;border-radius:10px;background:#070d1b;border:1px solid var(--border)" aria-label="2D fallback architecture canvas"></canvas>
      </div>
    `;
    const canvas = container.querySelector("canvas");
    const ctx = canvas.getContext("2d");
    const dpr = Math.min(window.devicePixelRatio || 1, 2);

    function draw() {
      const rect = canvas.getBoundingClientRect();
      canvas.width = Math.max(300, rect.width * dpr);
      canvas.height = Math.max(260, rect.height * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      const w = rect.width, h = rect.height;
      ctx.clearRect(0, 0, w, h);

      const mapX = (x) => w * 0.5 + (x + 1.1) * (w / 12.2);
      const mapY = (y) => h * 0.5 - y * (h / 7.2);
      const byId = Object.fromEntries(NODES_3D.map((n) => [n.id, n]));

      ctx.lineWidth = 1.5;
      EDGES_3D.forEach(([a, b]) => {
        const na = byId[a], nb = byId[b];
        ctx.strokeStyle = "rgba(148,163,184,0.3)";
        ctx.beginPath();
        ctx.moveTo(mapX(na.pos[0]), mapY(na.pos[1]));
        ctx.lineTo(mapX(nb.pos[0]), mapY(nb.pos[1]));
        ctx.stroke();
      });

      NODES_3D.forEach((n) => {
        const px = mapX(n.pos[0]), py = mapY(n.pos[1]);
        ctx.fillStyle = "#101b33";
        ctx.strokeStyle = n.hex;
        ctx.lineWidth = 2;
        ctx.beginPath();
        ctx.arc(px, py, 16, 0, Math.PI * 2);
        ctx.fill();
        ctx.stroke();
        ctx.fillStyle = "#e2e8f0";
        ctx.font = "600 10px Inter, system-ui, sans-serif";
        ctx.textAlign = "center";
        ctx.fillText(n.label, px, py + 28);
      });
    }
    draw();
    window.addEventListener("resize", draw);
    return { destroy() { window.removeEventListener("resize", draw); } };
  }

  function mount3DExplorer(container) {
    const prefersReduced = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (prefersReduced) {
      return mount2DFallback(container, "prefers-reduced-motion enabled");
    }

    container.innerHTML = `
      <div class="explorer-3d-shell" data-3d="shell">
        <div class="explorer-hud">
          <span class="chip cyan">Loading 3D WebGL Engine…</span>
          <div style="display:flex;gap:6px">
            <button class="btn btn-secondary btn-sm" data-3d="reset">Reset Camera</button>
            <a href="#architecture" class="btn btn-secondary btn-sm">2D View</a>
          </div>
        </div>
        <div class="explorer-info-card" data-3d="info">
          <h4>3D Architecture Explorer</h4>
          <p style="margin:0;color:var(--text-muted)">Drag to orbit · Scroll to zoom · Click any node to highlight incoming and outgoing connections.</p>
        </div>
      </div>
    `;

    const shell = container.querySelector('[data-3d="shell"]');
    const badge = shell.querySelector(".chip");
    const info = shell.querySelector('[data-3d="info"]');
    const resetBtn = shell.querySelector('[data-3d="reset"]');

    let disposed = false;
    let rafId = null;
    let fallbackCtrl = null;
    let renderer = null;

    loadThreeScript()
      .then((THREE) => {
        if (disposed) return;

        // Check WebGL support
        try {
          renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
        } catch (err) {
          fallbackCtrl = mount2DFallback(container, "WebGL unavailable");
          return;
        }

        badge.textContent = "WebGL 3D · Drag · Zoom · Click Node";
        renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
        renderer.setSize(shell.clientWidth, shell.clientHeight);
        shell.insertBefore(renderer.domElement, shell.firstChild);

        const scene = new THREE.Scene();
        const camera = new THREE.PerspectiveCamera(44, shell.clientWidth / shell.clientHeight, 0.1, 100);

        const ambient = new THREE.AmbientLight(0xcbd5e1, 0.9);
        const dirLight = new THREE.DirectionalLight(0x7dd3fc, 1.4);
        dirLight.position.set(6, 9, 8);
        scene.add(ambient, dirLight);

        // Subtle grid plane
        const grid = new THREE.GridHelper(18, 18, 0x1e293b, 0x111d33);
        grid.position.y = -3.4;
        scene.add(grid);

        const nodeMeshes = {};
        const pickables = [];
        const byId = {};

        NODES_3D.forEach((n) => {
          byId[n.id] = n;
          const isInfra = ["redis", "postgres", "kafka", "cassandra", "mailpit"].includes(n.id);
          const geo = n.id === "kafka"
            ? new THREE.CylinderGeometry(0.46, 0.46, 0.95, 16)
            : isInfra
              ? new THREE.OctahedronGeometry(0.54, 0)
              : new THREE.BoxGeometry(0.95, 0.62, 0.72);
          const mat = new THREE.MeshStandardMaterial({
            color: n.color,
            roughness: 0.35,
            metalness: 0.25,
            emissive: n.color,
            emissiveIntensity: 0.18,
          });
          const mesh = new THREE.Mesh(geo, mat);
          mesh.position.set(n.pos[0], n.pos[1], n.pos[2]);
          mesh.userData = n;
          scene.add(mesh);
          nodeMeshes[n.id] = mesh;
          pickables.push(mesh);

          // Label sprite
          const lCanvas = document.createElement("canvas");
          lCanvas.width = 256;
          lCanvas.height = 64;
          const lCtx = lCanvas.getContext("2d");
          lCtx.font = "700 22px Inter, system-ui, sans-serif";
          lCtx.textAlign = "center";
          lCtx.fillStyle = "#f8fafc";
          lCtx.fillText(n.label, 128, 30);
          lCtx.font = "600 18px monospace";
          lCtx.fillStyle = n.hex;
          lCtx.fillText(n.port, 128, 54);
          const tex = new THREE.CanvasTexture(lCanvas);
          const sprite = new THREE.Sprite(new THREE.SpriteMaterial({ map: tex, transparent: true }));
          sprite.position.set(n.pos[0], n.pos[1] + 0.78, n.pos[2]);
          sprite.scale.set(1.9, 0.48, 1);
          scene.add(sprite);
        });

        const edgeObjs = EDGES_3D.map(([a, b]) => {
          const p1 = new THREE.Vector3(...byId[a].pos);
          const p2 = new THREE.Vector3(...byId[b].pos);
          const lineGeo = new THREE.BufferGeometry().setFromPoints([p1, p2]);
          const lineMat = new THREE.LineBasicMaterial({ color: 0x475569, transparent: true, opacity: 0.55 });
          const line = new THREE.Line(lineGeo, lineMat);
          scene.add(line);

          const pkt = new THREE.Mesh(
            new THREE.SphereGeometry(0.085, 8, 8),
            new THREE.MeshBasicMaterial({ color: byId[b].color })
          );
          scene.add(pkt);
          return { a, b, p1, p2, line, lineMat, pkt, offset: Math.random(), speed: 0.22 + Math.random() * 0.22 };
        });

        // Orbit state
        let theta = 0.24, phi = 1.24, radius = 14.5;
        let dragging = false, moved = false, lastX = 0, lastY = 0;

        function updateCamera() {
          camera.position.set(
            radius * Math.sin(phi) * Math.sin(theta),
            radius * Math.cos(phi),
            radius * Math.sin(phi) * Math.cos(theta)
          );
          camera.lookAt(-0.4, 0.1, 0);
        }
        updateCamera();

        resetBtn.addEventListener("click", () => {
          theta = 0.24; phi = 1.24; radius = 14.5;
          updateCamera();
          edgeObjs.forEach((e) => { e.lineMat.color.setHex(0x475569); e.lineMat.opacity = 0.55; });
          info.innerHTML = `<h4>3D Architecture Explorer</h4><p style="margin:0;color:var(--text-muted)">Camera reset. Drag to orbit · Scroll to zoom · Click any node to inspect.</p>`;
        });

        const dom = renderer.domElement;
        const onDown = (ev) => { dragging = true; moved = false; lastX = ev.clientX; lastY = ev.clientY; };
        const onMove = (ev) => {
          if (!dragging) return;
          const dx = ev.clientX - lastX, dy = ev.clientY - lastY;
          if (Math.abs(dx) > 2 || Math.abs(dy) > 2) moved = true;
          theta -= dx * 0.007;
          phi = Math.max(0.35, Math.min(2.6, phi - dy * 0.007));
          lastX = ev.clientX; lastY = ev.clientY;
          updateCamera();
        };
        const onUp = (ev) => {
          dragging = false;
          if (moved) return;
          const rect = dom.getBoundingClientRect();
          const mouse = new THREE.Vector2(
            ((ev.clientX - rect.left) / rect.width) * 2 - 1,
            -((ev.clientY - rect.top) / rect.height) * 2 + 1
          );
          const ray = new THREE.Raycaster();
          ray.setFromCamera(mouse, camera);
          const hits = ray.intersectObjects(pickables);
          if (hits.length) {
            const n = hits[0].object.userData;
            info.innerHTML = `<h4 style="color:${n.hex}">${n.label} (${n.port})</h4><p style="margin:0;color:var(--text-muted)">${n.role}</p>`;
            edgeObjs.forEach((e) => {
              const match = e.a === n.id || e.b === n.id;
              e.lineMat.color.setHex(match ? n.color : 0x334155);
              e.lineMat.opacity = match ? 1.0 : 0.16;
            });
          }
        };
        const onWheel = (ev) => {
          ev.preventDefault();
          radius = Math.max(7.5, Math.min(24, radius + ev.deltaY * 0.01));
          updateCamera();
        };
        const onResize = () => {
          if (!shell.clientWidth || !shell.clientHeight) return;
          camera.aspect = shell.clientWidth / shell.clientHeight;
          camera.updateProjectionMatrix();
          renderer.setSize(shell.clientWidth, shell.clientHeight);
        };

        dom.addEventListener("pointerdown", onDown);
        window.addEventListener("pointermove", onMove);
        dom.addEventListener("pointerup", onUp);
        dom.addEventListener("wheel", onWheel, { passive: false });
        window.addEventListener("resize", onResize);

        const clock = new THREE.Clock();
        function animate() {
          if (disposed) return;
          rafId = requestAnimationFrame(animate);
          const dt = clock.getDelta();
          edgeObjs.forEach((e) => {
            e.offset = (e.offset + dt * e.speed) % 1;
            e.pkt.position.lerpVectors(e.p1, e.p2, e.offset);
          });
          Object.values(nodeMeshes).forEach((m) => {
            if (m.geometry.type === "OctahedronGeometry") m.rotation.y += dt * 0.45;
          });
          renderer.render(scene, camera);
        }
        animate();

        shell._cleanup = () => {
          dom.removeEventListener("pointerdown", onDown);
          window.removeEventListener("pointermove", onMove);
          dom.removeEventListener("pointerup", onUp);
          dom.removeEventListener("wheel", onWheel);
          window.removeEventListener("resize", onResize);
          renderer.dispose();
        };
      })
      .catch(() => {
        if (!disposed) fallbackCtrl = mount2DFallback(container, "CDN offline");
      });

    return {
      destroy() {
        disposed = true;
        if (rafId) cancelAnimationFrame(rafId);
        if (shell._cleanup) shell._cleanup();
        if (fallbackCtrl) fallbackCtrl.destroy();
      },
    };
  }

  window.Arch3D = { mount: mount3DExplorer };
})();
