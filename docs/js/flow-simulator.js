/* ============================================================================
   Interactive Distributed Architecture & Request Flow Simulator
   Supports Play/Pause/Restart/Prev/Next/Speed/Fullscreen/Node Click Inspector
   ============================================================================ */

(function () {
  const SVG_NS = "http://www.w3.org/2000/svg";

  function el(tag, attrs, text) {
    const node = document.createElementNS(SVG_NS, tag);
    if (attrs) {
      Object.entries(attrs).forEach(([k, v]) => node.setAttribute(k, v));
    }
    if (text != null) node.textContent = text;
    return node;
  }

  function edgePath(from, to) {
    const x1 = from.x + from.w / 2;
    const y1 = from.y + from.h / 2;
    const x2 = to.x + to.w / 2;
    const y2 = to.y + to.h / 2;

    // Pick closest horizontal or vertical anchor faces
    const dx = x2 - x1;
    const dy = y2 - y1;
    let sx = x1, sy = y1, ex = x2, ey = y2;

    if (Math.abs(dx) >= Math.abs(dy)) {
      sx = dx > 0 ? from.x + from.w : from.x;
      ex = dx > 0 ? to.x : to.x + to.w;
      const mx = (sx + ex) / 2;
      return { d: `M ${sx} ${sy} C ${mx} ${sy}, ${mx} ${ey}, ${ex} ${ey}`, sx, sy, ex, ey };
    } else {
      sy = dy > 0 ? from.y + from.h : from.y;
      ey = dy > 0 ? to.y : to.y + to.h;
      const my = (sy + ey) / 2;
      return { d: `M ${sx} ${sy} C ${sx} ${my}, ${ex} ${my}, ${ex} ${ey}`, sx, sy, ex, ey };
    }
  }

  function mountFlowSimulator(container, options = {}) {
    const data = window.CHAT_DOCS;
    let scenarioKey = options.scenario || "message-send";
    if (!data.scenarios[scenarioKey]) scenarioKey = "message-send";

    let stepIdx = 0;
    let playing = false;
    let timer = null;
    let speed = 1;
    let selectedNodeId = null;

    const shell = document.createElement("div");
    shell.className = "sim-shell";

    const scenarioOptions = Object.entries(data.scenarios)
      .map(([k, s]) => `<option value="${k}" ${k === scenarioKey ? "selected" : ""}>${s.title}</option>`)
      .join("");

    shell.innerHTML = `
      <div class="sim-toolbar">
        <div class="sim-controls">
          <select class="sim-select" data-role="scenario" aria-label="Select flow scenario">${scenarioOptions}</select>
          <button class="btn btn-primary btn-sm" data-role="play" aria-label="Play flow">Play Flow</button>
          <button class="btn btn-secondary btn-sm" data-role="prev" aria-label="Previous step">Prev</button>
          <button class="btn btn-secondary btn-sm" data-role="next" aria-label="Next step">Next</button>
          <button class="btn btn-secondary btn-sm" data-role="restart" aria-label="Restart flow">Restart</button>
        </div>
        <div class="sim-controls">
          <label style="font-size:0.74rem;color:var(--text-dim);font-family:var(--font-mono)">Speed</label>
          <select class="sim-select" data-role="speed" aria-label="Playback speed">
            <option value="0.5">0.5x</option>
            <option value="1" selected>1x</option>
            <option value="1.5">1.5x</option>
            <option value="2">2x</option>
          </select>
          <button class="btn btn-ghost btn-sm" data-role="fullscreen" aria-label="Toggle fullscreen">Fullscreen</button>
        </div>
      </div>
      <div class="sim-progress"><div class="sim-progress-fill" data-role="progress"></div></div>
      <div class="sim-body">
        <div class="sim-canvas" data-role="canvas"></div>
        <aside class="sim-inspector" data-role="inspector">
          <div class="sim-step-badge" data-role="stepBadge">STEP 1</div>
          <h4 data-role="actionTitle"></h4>
          <p data-role="actionDetail"></p>
          <div class="sim-io" data-role="ioBox"></div>
          <div>
            <div style="font-size:0.68rem;text-transform:uppercase;letter-spacing:0.08em;color:var(--text-dim);margin-bottom:6px;font-weight:600">Scenario Steps</div>
            <div class="sim-steps-list" data-role="stepsList"></div>
          </div>
        </aside>
      </div>
    `;

    container.innerHTML = "";
    container.appendChild(shell);

    const canvas = shell.querySelector('[data-role="canvas"]');
    const svg = el("svg", { viewBox: "0 0 1046 500", role: "img", "aria-label": "Interactive distributed architecture diagram" });

    // Defs (arrowheads & glow filter)
    const defs = el("defs");
    const glow = el("filter", { id: "pktGlow", x: "-60%", y: "-60%", width: "220%", height: "220%" });
    glow.appendChild(el("feGaussianBlur", { stdDeviation: "3.2", result: "blur" }));
    const merge = el("feMerge");
    merge.appendChild(el("feMergeNode", { in: "blur" }));
    merge.appendChild(el("feMergeNode", { in: "SourceGraphic" }));
    glow.appendChild(merge);
    defs.appendChild(glow);
    svg.appendChild(defs);

    // Subtle zone backgrounds
    const zones = [
      { x: 14, y: 152, w: 294, h: 132, label: "EDGE & PROXY" },
      { x: 312, y: 20, w: 164, h: 262, label: "CONTROL PLANE" },
      { x: 496, y: 16, w: 174, h: 454, label: "MICROSERVICES" },
      { x: 698, y: 16, w: 168, h: 468, label: "DATA & MESSAGING" },
      { x: 882, y: 236, w: 148, h: 132, label: "RECIPIENT" },
    ];
    zones.forEach((z) => {
      svg.appendChild(el("rect", {
        x: z.x, y: z.y, width: z.w, height: z.h, rx: 12,
        fill: "#0d1629", "fill-opacity": 0.45, stroke: "#1e293b", "stroke-dasharray": "4 4",
      }));
      svg.appendChild(el("text", {
        x: z.x + 10, y: z.y + 14, fill: "#475569",
        "font-size": "9", "font-weight": "700", "letter-spacing": "0.1em",
        "font-family": "Inter, system-ui, sans-serif",
      }, z.label));
    });

    // Draw edges
    const edgeElements = {};
    const edgePathMap = {};
    const edgesLayer = el("g");
    data.edges.forEach((e) => {
      const from = data.nodes[e.from];
      const to = data.nodes[e.to];
      if (!from || !to) return;
      const geo = edgePath(from, to);
      const path = el("path", {
        d: geo.d,
        fill: "none",
        stroke: e.color,
        "stroke-width": 1.6,
        opacity: 0.45,
        class: "arch-edge" + (e.dashed ? " dash-animated" : ""),
        "data-edge-id": e.id,
      });
      if (e.dashed) path.setAttribute("stroke-dasharray", "5 5");
      edgesLayer.appendChild(path);
      edgeElements[e.id] = path;
      edgePathMap[e.id] = path;
    });
    svg.appendChild(edgesLayer);

    // Draw nodes
    const nodeElements = {};
    const nodesLayer = el("g");
    Object.values(data.nodes).forEach((n) => {
      const g = el("g", { class: "arch-node", tabindex: "0", role: "button", "aria-label": `${n.label} ${n.port}`, "data-node-id": n.id });
      const rect = el("rect", {
        class: "node-box",
        x: n.x, y: n.y, width: n.w, height: n.h, rx: 10,
        fill: "#101a30", stroke: n.color, "stroke-opacity": 0.65, "stroke-width": 1.3,
      });
      g.appendChild(rect);
      g.appendChild(el("text", {
        x: n.x + n.w / 2, y: n.y + 23, "text-anchor": "middle",
        fill: "#f8fafc", "font-size": "11.2", "font-weight": "700",
        "font-family": "Inter, system-ui, sans-serif",
      }, n.label));
      g.appendChild(el("text", {
        x: n.x + n.w / 2, y: n.y + 39, "text-anchor": "middle",
        fill: "#94a3b8", "font-size": "9.5",
        "font-family": "Inter, system-ui, sans-serif",
      }, n.sub));
      g.appendChild(el("text", {
        x: n.x + n.w / 2, y: n.y + n.h - 9, "text-anchor": "middle",
        fill: n.color, "font-size": "9.2", "font-weight": "600",
        "font-family": "JetBrains Mono, ui-monospace, monospace",
      }, n.port));

      const selectFn = () => {
        selectedNodeId = n.id;
        pause();
        renderNodeInspection(n);
        highlightNode(n.id);
      };
      g.addEventListener("click", selectFn);
      g.addEventListener("keydown", (ev) => {
        if (ev.key === "Enter" || ev.key === " ") {
          ev.preventDefault();
          selectFn();
        }
      });
      nodesLayer.appendChild(g);
      nodeElements[n.id] = g;
    });
    svg.appendChild(nodesLayer);

    // Animated packet
    const packet = el("circle", {
      r: 6.5, cx: -20, cy: -20, fill: "#38bdf8",
      filter: "url(#pktGlow)", opacity: 0,
    });
    svg.appendChild(packet);

    canvas.appendChild(svg);

    const playBtn = shell.querySelector('[data-role="play"]');
    const prevBtn = shell.querySelector('[data-role="prev"]');
    const nextBtn = shell.querySelector('[data-role="next"]');
    const restartBtn = shell.querySelector('[data-role="restart"]');
    const speedSel = shell.querySelector('[data-role="speed"]');
    const scenarioSel = shell.querySelector('[data-role="scenario"]');
    const fsBtn = shell.querySelector('[data-role="fullscreen"]');
    const progressFill = shell.querySelector('[data-role="progress"]');
    const stepBadge = shell.querySelector('[data-role="stepBadge"]');
    const actionTitle = shell.querySelector('[data-role="actionTitle"]');
    const actionDetail = shell.querySelector('[data-role="actionDetail"]');
    const ioBox = shell.querySelector('[data-role="ioBox"]');
    const stepsList = shell.querySelector('[data-role="stepsList"]');

    let rafId = null;

    function animatePacketAlongEdge(edgeId, color) {
      if (rafId) cancelAnimationFrame(rafId);
      const path = edgePathMap[edgeId];
      if (!path) {
        packet.setAttribute("opacity", 0);
        return;
      }
      const prefersReduced = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
      const len = path.getTotalLength();
      packet.setAttribute("fill", color || "#38bdf8");
      if (prefersReduced) {
        const pt = path.getPointAtLength(len / 2);
        packet.setAttribute("cx", pt.x);
        packet.setAttribute("cy", pt.y);
        packet.setAttribute("opacity", 1);
        return;
      }
      const start = performance.now();
      const duration = Math.max(420, 950 / speed);
      packet.setAttribute("opacity", 1);
      function tick(now) {
        const t = Math.min(1, (now - start) / duration);
        const eased = t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
        const pt = path.getPointAtLength(len * eased);
        packet.setAttribute("cx", pt.x);
        packet.setAttribute("cy", pt.y);
        if (t < 1) {
          rafId = requestAnimationFrame(tick);
        }
      }
      rafId = requestAnimationFrame(tick);
    }

    function highlightNode(nodeId) {
      const connectedEdges = data.edges.filter((e) => e.from === nodeId || e.to === nodeId);
      const connectedEdgeIds = new Set(connectedEdges.map((e) => e.id));
      const connectedNodes = new Set([nodeId]);
      connectedEdges.forEach((e) => {
        connectedNodes.add(e.from);
        connectedNodes.add(e.to);
      });
      Object.entries(nodeElements).forEach(([id, g]) => {
        g.classList.remove("active");
        g.classList.toggle("selected", id === nodeId);
        g.classList.toggle("dimmed", !connectedNodes.has(id));
      });
      Object.entries(edgeElements).forEach(([id, p]) => {
        p.classList.toggle("active", connectedEdgeIds.has(id));
        p.classList.toggle("dimmed", !connectedEdgeIds.has(id));
      });
      packet.setAttribute("opacity", 0);
    }

    function renderNodeInspection(node) {
      const incoming = data.edges.filter((e) => e.to === node.id).map((e) => data.nodes[e.from].label);
      const outgoing = data.edges.filter((e) => e.from === node.id).map((e) => data.nodes[e.to].label);
      stepBadge.textContent = `COMPONENT · ${node.port}`;
      actionTitle.textContent = node.label;
      actionDetail.textContent = node.desc;
      ioBox.innerHTML = `
        <div><strong>Input</strong>${node.input}</div>
        <div><strong>Output</strong>${node.output}</div>
        <div><strong>Inbound from</strong>${incoming.length ? incoming.join(", ") : "External / Origin"}</div>
        <div><strong>Outbound to</strong>${outgoing.length ? outgoing.join(", ") : "Terminal client / sink"}</div>
      `;
    }

    function renderStepsList() {
      const scenario = data.scenarios[scenarioKey];
      stepsList.innerHTML = "";
      scenario.steps.forEach((s, idx) => {
        const btn = document.createElement("button");
        btn.className = "sim-step-row" + (idx === stepIdx && !selectedNodeId ? " active" : "");
        btn.innerHTML = `<span class="num">${String(idx + 1).padStart(2, "0")}</span><span>${s.action}</span>`;
        btn.addEventListener("click", () => {
          selectedNodeId = null;
          stepIdx = idx;
          renderStep();
        });
        stepsList.appendChild(btn);
      });
    }

    function renderStep() {
      const scenario = data.scenarios[scenarioKey];
      const step = scenario.steps[stepIdx];
      const pct = ((stepIdx + 1) / scenario.steps.length) * 100;
      progressFill.style.width = `${pct}%`;

      Object.entries(nodeElements).forEach(([id, g]) => {
        g.classList.remove("selected", "dimmed");
        g.classList.toggle("active", id === step.node);
        if (id !== step.node) g.classList.add("dimmed");
      });
      Object.entries(edgeElements).forEach(([id, p]) => {
        p.classList.toggle("active", id === step.edge);
        p.classList.toggle("dimmed", id !== step.edge);
      });

      const nodeObj = data.nodes[step.node];
      stepBadge.textContent = `STEP ${stepIdx + 1} OF ${scenario.steps.length} · ${nodeObj.label}`;
      actionTitle.textContent = step.action;
      actionDetail.textContent = step.detail;
      ioBox.innerHTML = `
        <div><strong>Active Component</strong>${nodeObj.label} (${nodeObj.port})</div>
        <div><strong>Next Destination</strong>${step.next}</div>
        <div><strong>Scenario</strong>${scenario.description}</div>
      `;

      const edgeObj = data.edges.find((e) => e.id === step.edge);
      animatePacketAlongEdge(step.edge, edgeObj ? edgeObj.color : "#38bdf8");
      renderStepsList();
    }

    function pause() {
      playing = false;
      playBtn.textContent = "Play Flow";
      if (timer) {
        clearInterval(timer);
        timer = null;
      }
    }

    function play() {
      const scenario = data.scenarios[scenarioKey];
      selectedNodeId = null;
      if (stepIdx >= scenario.steps.length - 1) stepIdx = 0;
      playing = true;
      playBtn.textContent = "Pause";
      renderStep();
      if (timer) clearInterval(timer);
      timer = setInterval(() => {
        if (stepIdx < data.scenarios[scenarioKey].steps.length - 1) {
          stepIdx++;
          renderStep();
        } else {
          pause();
        }
      }, Math.max(900, 2100 / speed));
    }

    playBtn.addEventListener("click", () => (playing ? pause() : play()));
    prevBtn.addEventListener("click", () => {
      pause();
      selectedNodeId = null;
      stepIdx = Math.max(0, stepIdx - 1);
      renderStep();
    });
    nextBtn.addEventListener("click", () => {
      pause();
      selectedNodeId = null;
      stepIdx = Math.min(data.scenarios[scenarioKey].steps.length - 1, stepIdx + 1);
      renderStep();
    });
    restartBtn.addEventListener("click", () => {
      pause();
      selectedNodeId = null;
      stepIdx = 0;
      renderStep();
    });
    speedSel.addEventListener("change", () => {
      speed = parseFloat(speedSel.value) || 1;
      if (playing) {
        play();
      }
    });
    scenarioSel.addEventListener("change", () => {
      pause();
      selectedNodeId = null;
      scenarioKey = scenarioSel.value;
      stepIdx = 0;
      renderStep();
    });
    fsBtn.addEventListener("click", () => {
      const isFs = shell.classList.toggle("fullscreen");
      fsBtn.textContent = isFs ? "Exit Fullscreen" : "Fullscreen";
    });

    // Keyboard escape exits fullscreen
    const onKey = (ev) => {
      if (ev.key === "Escape" && shell.classList.contains("fullscreen")) {
        shell.classList.remove("fullscreen");
        fsBtn.textContent = "Fullscreen";
      }
    };
    document.addEventListener("keydown", onKey);

    renderStep();

    return {
      destroy() {
        pause();
        if (rafId) cancelAnimationFrame(rafId);
        document.removeEventListener("keydown", onKey);
      },
    };
  }

  window.FlowSimulator = { mount: mountFlowSimulator };
})();
