(function () {
  window.__jiguangLoaded = true;
  var base = "http://" + location.hostname + ":8791";
  try {
    var cs = document.currentScript;
    if (cs && cs.src) base = cs.src.replace(/\/player\.js.*$/, "");
  } catch (e) {
  }
  var endpoint = base + "/api/play";
  var lastSent = 0;

  function meta() {
    var title = "", artist = "";
    try {
      var m = navigator.mediaSession && navigator.mediaSession.metadata;
      if (m) {
        title = m.title || "";
        artist = m.artist || "";
      }
    } catch (e) {
    }
    return {title: title, artist: artist};
  }

  function post(body) {
    window.__jiguangSends = (window.__jiguangSends || 0) + 1;
    window.__jiguangLast = body;
    var sent = false;
    try {
      if (navigator.sendBeacon) {
        sent = navigator.sendBeacon(endpoint, new Blob([body], {type: "text/plain;charset=UTF-8"}));
      }
    } catch (e) {
      sent = false;
    }
    if (!sent) {
      try {
        fetch(endpoint, {method: "POST", mode: "no-cors", keepalive: true,
          headers: {"Content-Type": "text/plain"}, body: body}).catch(function () {
        });
      } catch (e) {
      }
    }
  }

  function send(el, force, hello) {
    try {
      var src = el ? (el.currentSrc || el.src || "") : "";
      if (src && src.indexOf("/track/") < 0) return;
      var m = src.match(/[?&]guid=([^&]+)/) || src.match(/\/track\/hls\/([0-9a-fA-F]+)\//);
      var guid = m ? decodeURIComponent(m[1]) : "";
      var info = meta();
      if (!hello && !guid && !info.title) return;
      var now = Date.now();
      if (!force && now - lastSent < 450) return;
      lastSent = now;
      var body = JSON.stringify({
        hello: !!hello,
        guid: guid,
        title: info.title,
        artist: info.artist,
        href: location.href,
        src: src.slice(0, 200),
        paused: el ? !!el.paused : true,
        positionMs: el ? Math.round((el.currentTime || 0) * 1000) : 0,
        durationMs: el ? Math.round((el.duration || 0) * 1000) : 0,
        rate: el ? (el.playbackRate || 1) : 1,
        ts: now
      });
      post(body);
    } catch (e) {
    }
  }

  function hook(el) {
    if (!el || el.__jiguangPlayer) return;
    el.__jiguangPlayer = 1;
    ["play", "pause", "playing", "seeking", "seeked", "ended", "loadedmetadata", "ratechange"]
      .forEach(function (ev) {
        el.addEventListener(ev, function () {
          send(el, true, false);
        }, {passive: true});
      });
    el.addEventListener("timeupdate", function () {
      send(el, false, false);
    }, {passive: true});
    send(el, true, false);
  }

  // 播放器的 audio 可能不挂到 DOM，必须从原型上钩 play/pause
  try {
    ["play", "pause"].forEach(function (fn) {
      var orig = HTMLMediaElement.prototype[fn];
      HTMLMediaElement.prototype[fn] = function () {
        try {
          hook(this);
        } catch (e) {
        }
        var result = orig.apply(this, arguments);
        try {
          send(this, true, false);
        } catch (e) {
        }
        return result;
      };
    });
  } catch (e) {
  }

  try {
    var create = document.createElement.bind(document);
    document.createElement = function (tag) {
      var el = create(tag);
      try {
        if (/^(audio|video)$/i.test(String(tag))) hook(el);
      } catch (e) {
      }
      return el;
    };
  } catch (e) {
  }

  function scan(root) {
    if (!root) return;
    if (root.tagName === "AUDIO" || root.tagName === "VIDEO") hook(root);
    if (root.querySelectorAll) {
      root.querySelectorAll("audio,video").forEach(hook);
    }
  }

  scan(document);
  setInterval(function () {
    scan(document);
  }, 3000);
  try {
    new MutationObserver(function (list) {
      for (var i = 0; i < list.length; i++) {
        var nodes = list[i].addedNodes;
        for (var j = 0; j < nodes.length; j++) scan(nodes[j]);
      }
    }).observe(document.documentElement, {childList: true, subtree: true});
  } catch (e) {
  }

  // 自检：只要脚本被加载，服务端就能看到这个 hello
  send(null, true, true);
})();
