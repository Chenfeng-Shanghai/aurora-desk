(() => {
  const $ = (id) => document.getElementById(id);
  const THEMES = [
    ["pixel", "像素伙伴"],
    ["text", "字境"],
    ["signal", "信号格"],
    ["ink", "墨团"],
    ["star", "星瞳"],
    ["night", "字境·静夜"],
  ];
  const CLOCKS = [
    ["flip", "翻页"],
    ["pixel", "像素"],
    ["color", "彩色"],
    ["blue", "蓝色数显"],
  ];
  const EN = {
    thinking: "THINKING",
    working: "WORKING",
    waiting: "WAITING",
    done: "DONE",
    error: "ERROR",
    idle: "IDLE",
  };
  let token = localStorage.getItem("aibox-token") || "";
  let theme = localStorage.getItem("aibox-theme") || "star";
  let clockStyle = localStorage.getItem("aibox-clock") || "flip";
  let snap = null;
  let wakeLock = null;
  let focusLeft = 25 * 60;
  let focusTotal = 25 * 60;
  let focusTimer = null;
  let audioCtx = null;

  function pad(n) { return String(n).padStart(2, "0"); }
  function clockText(d) { return pad(d.getHours()) + ":" + pad(d.getMinutes()) + ":" + pad(d.getSeconds()); }
  function mmss(ms) {
    const s = Math.max(0, Math.floor(ms / 1000));
    return pad(Math.floor(s / 60)) + ":" + pad(s % 60);
  }
  function fmtRate(n) {
    if (!n) return "0 B/s";
    if (n > 1048576) return (n / 1048576).toFixed(1) + " MB/s";
    if (n > 1024) return (n / 1024).toFixed(0) + " KB/s";
    return n + " B/s";
  }

  function showApp(on) {
    $("pair").classList.toggle("hidden", on);
    $("app").classList.toggle("hidden", !on);
  }

  async function hello() {
    try {
      const res = await fetch("/api/hello");
      const data = await res.json();
      const ips = data.ips || [];
      $("pairHost").textContent = location.host + (ips.length > 1 ? " · 也可 " + ips.filter((ip) => ip !== location.hostname).join(" / ") : "");
    } catch (err) {
      $("pairHost").textContent = "服务器没答应";
    }
  }

  async function pair() {
    const code = $("code").value.trim();
    $("pairMsg").textContent = "";
    const res = await fetch("/api/pair", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code }),
    });
    const data = await res.json();
    if (!data.ok) {
      $("pairMsg").textContent = data.error || "配对失败";
      return;
    }
    token = data.token;
    localStorage.setItem("aibox-token", token);
    showApp(true);
    poll();
  }

  async function poll() {
    if (!token) return;
    try {
      const res = await fetch("/api/state", { headers: { Authorization: "Bearer " + token } });
      if (res.status === 401) {
        localStorage.removeItem("aibox-token");
        token = "";
        showApp(false);
        return;
      }
      snap = await res.json();
      $("linkDot").classList.remove("off");
      render();
    } catch (err) {
      $("linkDot").classList.add("off");
    }
  }

  function render() {
    if (!snap) return;
    const agent = snap.agent || {};
    const state = agent.state || "idle";
    $("enState").textContent = EN[state] || "IDLE";
    $("zhState").textContent = agent.label || "待命";
    $("sigLabel").textContent = agent.label || "待命";
    $("agentTitle").textContent = agent.title || "没有进行中的会话";
    $("agentDetail").textContent = agent.detail || "";
    $("agentPill").textContent = agent.label || "待命";
    $("agentPill").className = "pill " + state;
    const bits = [];
    if (agent.model) bits.push(agent.model);
    if (agent.elapsed) bits.push("已进行 " + mmss(agent.elapsed * 1000));
    $("agentMeta").textContent = bits.join(" · ");
    $("themeStage").dataset.theme = theme;
    $("themeStage").dataset.state = state;
    renderGrid(agent.sessions || []);
    renderMonitor(snap.metrics || {});
    renderLyric(snap.music || {});
    $("pet").className = "pet " + state;
    $("petBubble").textContent = agent.label || "待命";
    $("petCaption").textContent = (agent.title ? agent.title + " · " : "") + (agent.detail || "小猫在桌边等着");
    drawPixel(state);
  }

  function renderGrid(sessions) {
    const slots = sessions.slice(0, 4);
    while (slots.length < 4) slots.push(null);
    $("grid").innerHTML = slots.map((item) => {
      if (!item) return '<div class="task empty"><b>空闲</b><span>这一格还没有任务</span></div>';
      return '<div class="task ' + item.state + '"><b>' + escapeHtml(item.title) + '</b><span>' +
        escapeHtml(item.label) + " · " + escapeHtml(item.detail || "") + "</span></div>";
    }).join("");
  }

  function renderMonitor(m) {
    const gauges = [
      ["CPU", m.cpu || 0],
      ["内存", m.mem || 0],
      ["磁盘", m.disk || 0],
    ];
    $("gauges").innerHTML = gauges.map(([name, val]) =>
      '<div class="gauge"><div class="ring" style="--p:' + val + '"><span>' + val + '%</span></div><small>' + name + "</small></div>"
    ).join("");
    const bars = [
      ["CPU温度", m.cpuTemp == null ? "—" : m.cpuTemp + "°C", Math.min(100, m.cpuTemp || 0)],
      ["交换分区", (m.swap || 0) + "%", m.swap || 0],
      ["系统盘", (m.rootDisk || 0) + "%", m.rootDisk || 0],
    ];
    $("bars").innerHTML = bars.map(([name, label, val]) =>
      '<div class="bar-row"><span>' + name + '</span><div class="track"><i style="width:' + val + '%"></i></div><b>' + label + "</b></div>"
    ).join("");
    $("net").innerHTML = "<span>下行 " + fmtRate(m.netRx) + "</span><span>上行 " + fmtRate(m.netTx) + "</span><span>负载 " +
      ((m.load || []).map((n) => n.toFixed(2)).join(" ") || "—") + "</span>";
    $("gpuNote").textContent = m.gpuNote || "";
  }

  function renderLyric(music) {
    const title = music.title || "还没检测到播放";
    const artists = (music.artists || []).join(" / ");
    $("song").textContent = title;
    $("artist").textContent = artists ? artists + (music.album ? " · " + music.album : "") : "admin · 飞牛音乐";
    let pos = music.positionMs || 0;
    if (music.playing && music.startedAt) {
      pos = Date.now() - (music.startedAt + (Date.now() - (snap.serverNow || Date.now())));
      pos = Math.max(0, Math.min(pos, music.durationMs || pos));
    }
    const cues = music.cues || [];
    let nowLine = music.playing ? "♪" : "未在播放";
    let nextLine = music.playing ? "" : (music.title ? "最近听过：" + music.title : "");
    if (music.playing && cues.length) {
      let idx = 0;
      for (let i = 0; i < cues.length; i++) if (cues[i].t <= pos) idx = i;
      nowLine = cues[idx].text;
      nextLine = cues[idx + 1] ? cues[idx + 1].text : "";
    } else if (!music.playing && music.reason === "last" && music.title) {
      nowLine = "这会儿没在听";
      nextLine = "最近一首：" + music.title;
    }
    $("lineNow").textContent = nowLine;
    $("lineNext").textContent = nextLine;
    const dur = music.durationMs || 0;
    $("seekBar").style.width = dur ? Math.min(100, pos * 100 / dur) + "%" : "0";
    $("pos").textContent = mmss(music.playing ? pos : 0);
    $("dur").textContent = mmss(dur);
    if (music.error) $("lyricNote").textContent = "飞牛音乐这会儿读不到：" + music.error;
  }

  function escapeHtml(text) {
    return String(text || "").replace(/[&<>"]/g, (ch) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[ch]));
  }

  function drawPixel(state) {
    const canvas = $("pixel");
    const ctx = canvas.getContext("2d");
    const w = canvas.width, h = canvas.height;
    ctx.clearRect(0, 0, w, h);
    const t = Date.now() / 180;
    const bob = Math.sin(t) * (state === "working" ? 5 : 3);
    const blink = Math.floor(Date.now() / 160) % 18 === 0;
    ctx.imageSmoothingEnabled = false;
    const s = 8;
    const ox = 168, oy = 118 + bob;
    const block = (x, y, ww, hh, color) => {
      ctx.fillStyle = color;
      ctx.fillRect(ox + x * s, oy + y * s, ww * s, hh * s);
    };
    block(2, 0, 8, 2, "#ffb067");
    block(1, 2, 10, 6, "#ff8a3d");
    block(3, 3, 6, 3, "#ffe0bf");
    if (!blink) {
      block(4, 4, 1, 1, "#1b2838");
      block(7, 4, 1, 1, "#1b2838");
    }
    block(2, 8, 8, 5, "#3d8fd4");
    block(10, 9, 3, 2, "#ffe0bf");
    block(14, 10, 10, 7, "#16324f");
    block(15, 11, 8, 4, "#0c1c30");
    const lamp = state === "error" ? "#ff5d73" : state === "done" ? "#3dde9a" : "#9dffc3";
    if (!blink) block(17, 12, 2, 2, lamp);
    block(14, 17, 12, 2, "#2c4664");
    if (state === "thinking") {
      const n = Math.floor(Date.now() / 280) % 3;
      for (let i = 0; i < 3; i++) block(26 + i * 2, 8, 1, 1, i === n ? "#b6ffe4" : "#35506e");
    }
    if (state === "idle") block(6, -3 + Math.sin(t) , 1, 2, "#8ea4bd");
  }
  function px(ctx, x, y, w, h, color) {
    ctx.fillStyle = color;
    ctx.fillRect(x * 6, y * 6, w * 6, h * 6);
  }

  function renderClock() {
    const d = new Date();
    $("miniClock").textContent = clockText(d).slice(0, 5);
    const h = pad(d.getHours()), m = pad(d.getMinutes()), s = pad(d.getSeconds());
    const board = $("clockBoard");
    if (clockStyle === "flip") board.innerHTML = '<div class="flip"><b>' + h + '</b><i>:</i><b>' + m + '</b><i>:</i><b>' + s + "</b></div>";
    else if (clockStyle === "pixel") board.innerHTML = '<div class="pixel-clock">' + h + ":" + m + ":" + s + "</div>";
    else if (clockStyle === "color") board.innerHTML = '<div class="color-clock"><span>' + h + '</span>:<span>' + m + '</span>:<span>' + s + "</span></div>";
    else board.innerHTML = '<div class="blue-clock">' + h + ":" + m + ":" + s + "</div>";
  }

  function buildChips(host, items, current, onPick) {
    host.innerHTML = items.map(([id, label]) =>
      '<button type="button" data-id="' + id + '" class="' + (id === current ? "on" : "") + '">' + label + "</button>"
    ).join("");
    host.querySelectorAll("button").forEach((btn) => btn.addEventListener("click", () => onPick(btn.dataset.id)));
  }

  function setTheme(id) {
    theme = id;
    localStorage.setItem("aibox-theme", id);
    buildChips($("themes"), THEMES, theme, setTheme);
    if (snap) render();
  }
  function setClock(id) {
    clockStyle = id;
    localStorage.setItem("aibox-clock", id);
    buildChips($("clockStyles"), CLOCKS, clockStyle, setClock);
    renderClock();
  }

  function setView(name) {
    document.querySelectorAll(".view").forEach((el) => el.classList.toggle("on", el.id === "view-" + name));
    document.querySelectorAll(".nav button").forEach((el) => el.classList.toggle("on", el.dataset.view === name));
    const titles = { status: "AI 工作状态", monitor: "设备性能", lyric: "正在听的歌", clock: "桌面时钟", pet: "桌宠小猫", focus: "专注倒计时" };
    $("kicker").textContent = titles[name] || "灵驹副屏";
  }

  async function toggleWake() {
    try {
      if (wakeLock) {
        await wakeLock.release();
        wakeLock = null;
        $("wakeBtn").classList.remove("on");
        return;
      }
      wakeLock = await navigator.wakeLock.request("screen");
      $("wakeBtn").classList.add("on");
      wakeLock.addEventListener("release", () => $("wakeBtn").classList.remove("on"));
    } catch (err) {
      $("wakeBtn").textContent = "常亮不可用";
    }
  }

  function beep() {
    try {
      audioCtx = audioCtx || new (window.AudioContext || window.webkitAudioContext)();
      const o = audioCtx.createOscillator();
      const g = audioCtx.createGain();
      o.frequency.value = 880;
      o.connect(g);
      g.connect(audioCtx.destination);
      g.gain.setValueAtTime(0.0001, audioCtx.currentTime);
      g.gain.exponentialRampToValueAtTime(0.2, audioCtx.currentTime + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, audioCtx.currentTime + 0.45);
      o.start();
      o.stop(audioCtx.currentTime + 0.5);
    } catch (err) { /* 没声音也能看提醒 */ }
  }

  function paintFocus() {
    const left = Math.max(0, focusLeft);
    $("focusTime").textContent = pad(Math.floor(left / 60)) + ":" + pad(left % 60);
    const arc = $("focusArc");
    const len = 327;
    arc.style.strokeDashoffset = String(len * (1 - left / focusTotal));
    $("focusLabel").textContent = focusTimer ? "专注中" : "专注模式";
  }
  function setFocus(min) {
    if (focusTimer) return;
    focusTotal = min * 60;
    focusLeft = focusTotal;
    paintFocus();
    document.querySelectorAll(".focus-actions button").forEach((btn) => {
      btn.classList.toggle("on", Number(btn.dataset.min) === min);
    });
  }
  function toggleFocus() {
    if (focusTimer) {
      clearInterval(focusTimer);
      focusTimer = null;
      $("focusToggle").textContent = "继续";
      paintFocus();
      return;
    }
    if (focusLeft <= 0) focusLeft = focusTotal;
    $("focusToggle").textContent = "暂停";
    focusTimer = setInterval(() => {
      focusLeft -= 1;
      paintFocus();
      if (focusLeft <= 0) {
        clearInterval(focusTimer);
        focusTimer = null;
        $("focusToggle").textContent = "开始专注";
        $("alarmText").textContent = "专注结束，可以歇一下";
        $("alarm").classList.remove("hidden");
        beep();
      }
    }, 1000);
  }

  $("pairBtn").addEventListener("click", pair);
  $("code").addEventListener("keydown", (ev) => { if (ev.key === "Enter") pair(); });
  document.querySelectorAll(".nav button").forEach((btn) => btn.addEventListener("click", () => setView(btn.dataset.view)));
  $("wakeBtn").addEventListener("click", toggleWake);
  document.querySelectorAll(".focus-actions button").forEach((btn) => btn.addEventListener("click", () => setFocus(Number(btn.dataset.min))));
  $("focusToggle").addEventListener("click", toggleFocus);
  $("alarmOff").addEventListener("click", () => $("alarm").classList.add("hidden"));

  buildChips($("themes"), THEMES, theme, setTheme);
  buildChips($("clockStyles"), CLOCKS, clockStyle, setClock);
  setTheme(theme);
  paintFocus();
  renderClock();
  setInterval(renderClock, 1000);
  setInterval(() => { if (theme === "pixel") drawPixel((snap && snap.agent && snap.agent.state) || "idle"); }, 80);
  hello();
  if (token) {
    showApp(true);
    poll();
  }
  setInterval(poll, 2000);
})();
