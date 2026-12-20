#!/usr/bin/env python3
"""极光副屏服务：智能体状态 + 飞牛音乐 + 本机性能。

管理页只走飞牛统一网关（平台登录）；LAN 8791 只提供带 token 的设备 API。
"""
import hmac
import html as html_lib
import ipaddress
import json
import glob
import os
import re
import secrets
import sqlite3
import socketserver
import subprocess
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

ROOT = os.path.dirname(os.path.abspath(__file__))
STATIC = os.path.join(ROOT, "static")
DATA = os.environ.get("AURORA_DATA") or os.path.join(ROOT, "data")
PAIR_PATH = os.path.join(DATA, "pair.json")
SESSIONS_ENV = os.environ.get("AURORA_SESSIONS", "")
MUSIC_DB_ENV = os.environ.get("AURORA_MUSIC_DB", "")
LYRIC_DIR_ENV = os.environ.get("AURORA_LYRIC_DIR", "")
COVER_DIR_ENV = os.environ.get("AURORA_COVER_DIR", "")
SESSIONS = SESSIONS_ENV or "/vol2/@apphome/fn-deepseek-harness/sessions"
MUSIC_DB = MUSIC_DB_ENV or "/usr/local/apps/@appdata/trim.music/db/music.db"
LYRIC_DIR = LYRIC_DIR_ENV or "/vol2/@appmeta/trim.music/lyric-sqlite"
COVER_DIR = COVER_DIR_ENV or "/vol2/@appmeta/trim.music/cover"
COVER_ROOTS = []
CACHE_DIR = os.path.join(DATA, "cache")
PORT = int(os.environ.get("AURORA_PORT", "8791"))
APP_VERSION = os.environ.get("AURORA_VERSION", "5.0.12")
AURORA_BIND = os.environ.get("AURORA_BIND", "lan")
GATEWAY_PREFIX = os.environ.get("GATEWAY_PREFIX", "").rstrip("/")
AURORA_SOCKET = os.environ.get("AURORA_SOCKET", "")
AURORA_ALLOWED_USERS = os.environ.get("AURORA_ALLOWED_USERS", "")
APK_PATH = os.path.join(STATIC, "download", "aurora-desk.apk")
APK_URL = os.environ.get(
    "AURORA_APK_URL",
    "https://github.com/Chenfeng-Shanghai/aurora-desk/releases/latest/download/aurora-desk-5.2.2.apk")
PAUSE_GAP = float(os.environ.get("AURORA_PAUSE_GAP", "7"))
SCAN_GAP = 0.35

TOOL_LABELS = {
    "bash": "执行命令", "read": "阅读文件", "grep": "搜索内容", "glob": "查找文件",
    "edit": "修改文件", "write": "写入文件", "web_search": "检索资料", "web_fetch": "打开网页",
    "skill": "加载技能", "todo_write": "整理任务", "subagent": "分派子任务",
    "present": "整理结果", "read_image": "查看图片",
}
STATE_LABEL = {
    "thinking": "思考中", "working": "工作中", "waiting": "等待你",
    "done": "已完成", "error": "出错了", "idle": "待命", "unavailable": "未连接",
}


def _authorized_paths():
    raw = os.environ.get("TRIM_DATA_ACCESSIBLE_PATHS", "")
    return [p.strip() for p in raw.split(":") if p.strip()]


def _volume_roots():
    return [p for p in sorted(glob.glob("/vol*")) if os.path.isdir(p)]


def _first_existing(paths, kind):
    check = os.path.isdir if kind == "dir" else os.path.isfile
    for path in paths:
        if path and check(path):
            return path
    return ""


def resolve_data_paths():
    """探测多卷数据源，并优先采用用户授权的目录。

    应用仍然可以手工 ACL；这里只读已知目录，不自动修改权限。
    """
    global SESSIONS, MUSIC_DB, LYRIC_DIR, COVER_ROOTS, COVER_DIR
    volumes = _volume_roots()
    auth = _authorized_paths()

    db_candidates = []
    if MUSIC_DB_ENV:
        db_candidates.append(MUSIC_DB_ENV)
    db_candidates.append("/usr/local/apps/@appdata/trim.music/db/music.db")
    for volume in volumes:
        db_candidates.append(volume + "/@appdata/trim.music/db/music.db")
        db_candidates.append(volume + "/@appmeta/trim.music/db/music.db")
    for path in auth:
        if os.path.isfile(path):
            db_candidates.append(path)
        else:
            base = path.rstrip("/")
            db_candidates.extend([
                base + "/db/music.db",
                base + "/music.db",
                base + "/trim.music/db/music.db",
                base + "/@appdata/trim.music/db/music.db",
                base + "/@appmeta/trim.music/db/music.db",
            ])
    MUSIC_DB = _first_existing(db_candidates, "file") or MUSIC_DB_ENV \
        or "/usr/local/apps/@appdata/trim.music/db/music.db"

    lyric_candidates = []
    if LYRIC_DIR_ENV:
        lyric_candidates.append(LYRIC_DIR_ENV)
    for volume in volumes:
        lyric_candidates.append(volume + "/@appmeta/trim.music/lyric-sqlite")
    for path in auth:
        base = path.rstrip("/")
        lyric_candidates.extend([
            base + "/lyric-sqlite",
            base + "/trim.music/lyric-sqlite",
            base + "/@appmeta/trim.music/lyric-sqlite",
        ])
        if os.path.basename(base) == "lyric-sqlite":
            lyric_candidates.append(base)
    LYRIC_DIR = _first_existing(lyric_candidates, "dir") or LYRIC_DIR_ENV \
        or "/vol2/@appmeta/trim.music/lyric-sqlite"

    cover_candidates = []
    if COVER_DIR_ENV:
        root = COVER_DIR_ENV.rstrip("/")
        if os.path.basename(root) in ("album", "track", "artist") \
                and os.path.basename(os.path.dirname(root)) == "cover":
            root = os.path.dirname(root)
        cover_candidates.append(root)
    for volume in volumes:
        cover_candidates.append(volume + "/@appmeta/trim.music/cover")
    for path in auth:
        base = path.rstrip("/")
        cover_candidates.extend([
            base + "/cover",
            base + "/trim.music/cover",
            base + "/@appmeta/trim.music/cover",
        ])
        if os.path.basename(base) == "trim.music":
            cover_candidates.append(base + "/cover")
        if os.path.basename(base) == "@appmeta":
            cover_candidates.append(base + "/trim.music/cover")
        if os.path.basename(base) == "cover":
            cover_candidates.append(base)
        if os.path.basename(base) in ("album", "track", "artist") \
                and os.path.basename(os.path.dirname(base)) == "cover":
            cover_candidates.append(os.path.dirname(base))
    COVER_ROOTS = []
    for root in cover_candidates:
        if root and os.path.isdir(root) and root not in COVER_ROOTS:
            COVER_ROOTS.append(root)
    COVER_DIR = COVER_ROOTS[0] if COVER_ROOTS else (
        COVER_DIR_ENV or "/vol2/@appmeta/trim.music/cover")

    sessions_candidates = []
    if SESSIONS_ENV:
        sessions_candidates.append(SESSIONS_ENV)
    for volume in volumes:
        sessions_candidates.append(volume + "/@apphome/fn-deepseek-harness/sessions")
    for path in auth:
        base = path.rstrip("/")
        sessions_candidates.extend([
            base + "/sessions",
            base + "/fn-deepseek-harness/sessions",
            base + "/@apphome/fn-deepseek-harness/sessions",
        ])
        if os.path.basename(base) == "sessions":
            sessions_candidates.append(base)
        if os.path.basename(base) == "fn-deepseek-harness":
            sessions_candidates.append(base + "/sessions")
        if os.path.basename(base) == "@apphome":
            sessions_candidates.append(base + "/fn-deepseek-harness/sessions")
    SESSIONS = _first_existing(sessions_candidates, "dir") or SESSIONS_ENV \
        or "/vol2/@apphome/fn-deepseek-harness/sessions"


resolve_data_paths()


def now_ms():
    return int(time.time() * 1000)


def load_pair():
    os.makedirs(DATA, exist_ok=True)
    if os.path.isfile(PAIR_PATH):
        try:
            with open(PAIR_PATH, "r", encoding="utf-8") as fh:
                return json.load(fh)
        except (OSError, json.JSONDecodeError):
            pass
    data = {"code": "%08d" % secrets.randbelow(100000000),
            "token": secrets.token_urlsafe(24), "createdAt": now_ms()}
    tmp = PAIR_PATH + ".tmp"
    with open(tmp, "w", encoding="utf-8") as fh:
        json.dump(data, fh, ensure_ascii=False, indent=1)
    os.replace(tmp, PAIR_PATH)
    os.chmod(PAIR_PATH, 0o600)
    return data


PAIR = load_pair()
FAILS = {"global": {"n": 0, "until": 0.0}, "by_ip": {}}
FAILS_LOCK = threading.Lock()
BALANCE_LOCK = threading.Lock()
BALANCE = {"ok": False, "currency": "CNY", "total": 0.0, "granted": 0.0,
           "topped": 0.0, "available": False, "updated": 0, "error": "加载中"}
KEY_FILE = os.path.join(DATA, "deepseek.key")


TUNNEL_IF_PREFIXES = (
    "wg", "tun", "tap", "ppp", "ipsec", "vti", "xfrm", "tailscale", "zt",
    "docker", "veth", "br-", "virbr", "cni", "flannel", "kube", "calico",
    "cilium", "gre", "gretap", "erspan", "sit", "ip6tnl", "utun", "lxcbr",
    "lxdbr", "podman", "tunl", "ipip", "wireguard",
)


def is_tunnel_if(name):
    """VPN / tunnel / container interfaces must not be exposed by the LAN API."""
    return (name or "").lower().startswith(TUNNEL_IF_PREFIXES)


def lan_ips():
    ips = []
    try:
        out = subprocess.check_output(["ip", "-4", "-o", "addr", "show"], text=True)
    except (OSError, subprocess.CalledProcessError):
        return ["127.0.0.1"]
    for line in out.splitlines():
        parts = line.split()
        if len(parts) < 4 or parts[2] != "inet":
            continue
        ifname, ip = parts[1], parts[3].split("/")[0]
        if is_tunnel_if(ifname) or ip.startswith(("127.", "172.", "198.18.")):
            continue
        ips.append(ip)
    return ips or ["127.0.0.1"]


def private_lan_ips():
    out = []
    for ip in lan_ips():
        try:
            addr = ipaddress.ip_address(ip)
        except ValueError:
            continue
        if addr.is_private and not addr.is_loopback:
            out.append(ip)
    return out


def primary_lan_ip():
    ips = private_lan_ips()
    for ip in ips:
        if ip.startswith("192.168."):
            return ip
    for ip in ips:
        if ip.startswith("10."):
            return ip
    return ips[0] if ips else "127.0.0.1"


def bind_hosts():
    mode = AURORA_BIND.strip().lower()
    if mode in ("0.0.0.0", "::"):
        return [mode]
    if mode in ("lan", ""):
        return private_lan_ips() or ["127.0.0.1"]
    return [x.strip() for x in mode.split(",") if x.strip()]


def read_text(path):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            return fh.read().strip()
    except OSError:
        return ""


def decode_ws(name):
    out, i = [], 0
    while i < len(name):
        if name[i] == "~" and i + 4 < len(name):
            part = name[i + 1:i + 5]
            if all(c in "0123456789abcdefABCDEF" for c in part):
                out.append(chr(int(part, 16)))
                i += 5
                continue
        out.append("/" if name[i] == "-" else name[i])
        i += 1
    text = "".join(out).strip("/")
    return text.rsplit("/", 1)[-1] or "会话"


def tool_label(name):
    return TOOL_LABELS.get(name, "处理「%s」" % name) if name else ""


def parse_ts(value):
    if not value:
        return None
    text = str(value).strip()
    if "." in text:
        head, frac = text.split(".", 1)
        digits, tz = [], ""
        for ch in frac:
            if ch.isdigit() and len(digits) < 6:
                digits.append(ch)
            else:
                tz = frac[len(digits):]
                break
        text = head + "." + "".join(digits).ljust(6, "0") + tz.replace(" ", "")
    text = text.replace(" ", "T")
    try:
        from datetime import datetime
        dt = datetime.fromisoformat(text)
    except ValueError:
        return None
    if dt.tzinfo is None:
        from datetime import timezone
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.timestamp()


def parse_lrc(text):
    cues = []
    for raw in (text or "").splitlines():
        line = raw.strip()
        if not line.startswith("["):
            continue
        times, rest = [], line
        while rest.startswith("[") and "]" in rest:
            stamp, rest = rest[1:].split("]", 1)
            parts = stamp.split(":")
            if len(parts) < 2 or not parts[0].replace("-", "").isdigit():
                rest = "[" + stamp + "]" + rest
                break
            try:
                sec = (int(parts[0]) * 3600 + int(parts[1]) * 60 + float(parts[2])) if len(parts) == 3 \
                    else (int(parts[0]) * 60 + float(parts[1]))
            except ValueError:
                break
            times.append(int(sec * 1000))
        lyric = rest.strip()
        if not lyric or lyric.startswith("["):
            continue
        for t in times:
            cues.append([t, lyric])
    cues.sort(key=lambda x: x[0])
    out = []
    for cue in cues:
        if out and out[-1][0] == cue[0] and out[-1][1] == cue[1]:
            continue
        out.append(cue)
    return out[:800]


def deepseek_key():
    key = os.environ.get("DEEPSEEK_API_KEY", "").strip()
    if key:
        return key
    try:
        with open(KEY_FILE, "r", encoding="utf-8") as fh:
            return fh.readline().strip()
    except OSError:
        return ""


def refresh_balance():
    key = deepseek_key()
    if not key:
        with BALANCE_LOCK:
            BALANCE.update(ok=False, error="未配置 DeepSeek API Key", updated=int(time.time() * 1000))
        return
    try:
        req = urllib.request.Request(
            "https://api.deepseek.com/user/balance",
            headers={"Authorization": "Bearer " + key, "Accept": "application/json"})
        with urllib.request.urlopen(req, timeout=15) as resp:
            data = json.loads(resp.read(20000).decode("utf-8", "replace"))
        infos = data.get("balance_infos") or []
        chosen = None
        for item in infos:
            if str(item.get("currency", "")).upper() == "CNY":
                chosen = item
                break
        if chosen is None and infos:
            chosen = infos[0]
        if not chosen:
            raise ValueError("empty balance_infos")
        with BALANCE_LOCK:
            BALANCE.update(
                ok=True,
                currency=str(chosen.get("currency", "CNY")).upper(),
                total=float(chosen.get("total_balance") or 0),
                granted=float(chosen.get("granted_balance") or 0),
                topped=float(chosen.get("topped_up_balance") or 0),
                available=bool(data.get("is_available")),
                updated=int(time.time() * 1000),
                error="")
    except Exception as exc:  # noqa: BLE001
        with BALANCE_LOCK:
            BALANCE.update(ok=False, error=str(exc)[:160], updated=int(time.time() * 1000))


def balance_loop():
    refresh_balance()
    while True:
        time.sleep(180)
        refresh_balance()


COVER_ACCENT = {}


def cover_file(guid, size="w600"):
    if not guid or len(guid) < 2:
        return None
    roots = list(COVER_ROOTS) or [COVER_DIR]
    for root in roots:
        for sub in ("album", "track", "artist", ""):
            base = os.path.join(root, sub) if sub else root
            for suffix in (size, "w400", "w160", ""):
                name = guid + ("_" + suffix + ".jpg" if suffix else "")
                path = os.path.join(base, guid[:2], name)
                if os.path.isfile(path):
                    return path
    return None


def accent_of(guid):
    if not guid:
        return ""
    if guid in COVER_ACCENT:
        return COVER_ACCENT[guid]
    path = cover_file(guid)
    color = ""
    if path:
        try:
            out = subprocess.check_output(
                ["convert", path, "-resize", "1x1!", "-format", "%[pixel:p{0,0}]", "info:"],
                text=True, stderr=subprocess.DEVNULL, timeout=8)
            m = re.search(r"srgb(?:a)?\(([^)]+)\)", out)
            if m:
                parts = [x.strip().rstrip("%") for x in m.group(1).split(",")[:3]]
                vals = []
                for x in parts:
                    v = float(x)
                    if "%" in m.group(1):
                        v = v * 255 / 100.0
                    vals.append(max(0, min(255, int(round(v)))))
                r, g, b = vals
                # 太暗的颜色抬亮一点，太灰的补一点饱和
                mx = max(r, g, b) or 1
                if mx < 96:
                    k = 150.0 / mx
                    r, g, b = (min(255, int(c * k)) for c in (r, g, b))
                color = "#%02X%02X%02X" % (r, g, b)
        except (OSError, subprocess.SubprocessError):
            color = ""
    COVER_ACCENT[guid] = color
    return color


def blurred_cover(guid):
    if not guid:
        return None
    os.makedirs(CACHE_DIR, exist_ok=True)
    dst = os.path.join(CACHE_DIR, "blur_" + guid + ".jpg")
    if os.path.isfile(dst):
        return dst
    src = cover_file(guid, "w400")
    if not src:
        return None
    try:
        subprocess.run(
            ["convert", src, "-resize", "80x80^", "-gravity", "center", "-extent", "80x80",
             "-blur", "0x18", "-quality", "82", dst],
            check=True, stderr=subprocess.DEVNULL, timeout=12)
    except (OSError, subprocess.SubprocessError):
        return None
    return dst


class Music:
    """按播放记录时间推算位置；检测到心跳后，心跳超时视为暂停。"""

    def __init__(self):
        self.lock = threading.Lock()
        self.meta = {}
        self.cues = []
        self.rev = 0
        self.track_id = None
        self.stamp = None
        self.started = None
        self.play_count = None
        self.last_heartbeat = None
        self.heartbeat_seen = False
        self.paused = False
        self.frozen_pos = 0.0
        self.error = ""
        self.accent = "#7FD7FF"
        self.lyric_cache = {}

    def _query(self):
        if not MUSIC_DB or not os.path.isfile(MUSIC_DB):
            raise sqlite3.OperationalError("music database not found")
        con = sqlite3.connect("file:%s?mode=ro" % MUSIC_DB, uri=True, timeout=2)
        con.row_factory = sqlite3.Row
        try:
            base = """
                select h.track_id, h.play_count, h.created_at, h.updated_at,
                       t.guid as tguid, t.title, t.duration_ms, al.name as album,
                       t.cover_guid as tcover, al.cover_guid as acover,
                       (select l.stored_guid from lyric l where l.track_id=t.id order by l.id desc limit 1) as lyric_guid
                from play_history h
                join track t on t.id = h.track_id
                left join album al on al.id = t.album_id
            """
            tail = " order by h.updated_at desc limit 1"
            # 不绑定某个用户名：直接取全库最新播放记录。
            row = con.execute(base + tail).fetchone()
            if not row:
                return None
            artists = [r[0] for r in con.execute(
                """select a.name from track_artist ta join artist a on a.id=ta.artist_id
                   where ta.track_id=? order by ta.artist_order, ta.id""", (row["track_id"],))]
            tcover = row["tcover"] or ""
            acover = row["acover"] or ""
            cover = ""
            for guid in (tcover, acover):
                if guid and cover_file(guid):
                    cover = guid
                    break
            if not cover:
                cover = tcover or acover or ""
            return {"id": row["track_id"], "title": row["title"] or "", "album": row["album"] or "",
                    "artists": artists, "duration": int(row["duration_ms"] or 0),
                    "updated": row["updated_at"] or "", "lyric": row["lyric_guid"],
                    "guid": row["tguid"] or "",
                    "cover": cover, "play_count": row["play_count"],
                    "created": row["created_at"] or ""}
        finally:
            con.close()

    def _lyric(self, guid, track_id):
        if track_id in self.lyric_cache:
            return self.lyric_cache[track_id]
        text = ""
        if guid and os.path.isdir(LYRIC_DIR):
            for name in sorted(os.listdir(LYRIC_DIR)):
                if not name.endswith(".db") or name.endswith(("-wal", "-shm")):
                    continue
                try:
                    con = sqlite3.connect("file:%s?mode=ro" % os.path.join(LYRIC_DIR, name), uri=True)
                    row = con.execute("select content from lyric_content where guid=? limit 1", (guid,)).fetchone()
                    con.close()
                except sqlite3.Error:
                    continue
                if row and row[0] is not None:
                    text = row[0] if isinstance(row[0], str) else row[0].decode("utf-8", "replace")
                    break
        cues = parse_lrc(text)
        self.lyric_cache[track_id] = cues
        if len(self.lyric_cache) > 40:
            self.lyric_cache.clear()
        return cues

    def tick(self):
        if not MUSIC_DB or not os.path.isfile(MUSIC_DB):
            with self.lock:
                self.meta = {}
                self.error = "music_db_missing"
            return
        try:
            data = self._query()
        except sqlite3.Error:
            with self.lock:
                self.meta = {}
                self.error = "music_db_unavailable"
            return
        if not data:
            with self.lock:
                self.meta = {}
                self.error = ""
            return
        now = time.time()
        with self.lock:
            self.error = ""
            self.meta = data
            new_play = (data["id"] != self.track_id
                        or data["play_count"] != self.play_count)
            if new_play:
                self.track_id = data["id"]
                self.play_count = data["play_count"]
                self.stamp = data["updated"]
                self.started = parse_ts(data["updated"])
                self.last_heartbeat = self.started or now
                self.heartbeat_seen = False
                self.paused = False
                self.frozen_pos = 0.0
                self.cues = self._lyric(data["lyric"], data["id"])
                self.accent = accent_of(data.get("cover", "")) or "#7FD7FF"
                self.rev += 1
            elif data["updated"] != self.stamp:
                # 同一首、同一 play_count 的 updated_at 变化是播放心跳，不能重置进度。
                self.stamp = data["updated"]
                self.heartbeat_seen = True
                if self.paused:
                    self.started = now - (self.frozen_pos / 1000.0)
                    self.paused = False
                self.last_heartbeat = now
            dur = int(data.get("duration") or 0)
            if self.started:
                elapsed = max(0.0, now - self.started)
                if dur > 0 and elapsed * 1000 >= dur:
                    self.paused = True
                    self.frozen_pos = float(dur)
                elif self.heartbeat_seen and not self.paused and self.last_heartbeat:
                    # 只有确认过 DB 在播放中更新过，才用“心跳超时”判断暂停，
                    # 避免只写开播时间的音乐库被误判为暂停。
                    if now - self.last_heartbeat > max(PAUSE_GAP + 3.0, 10.0):
                        self.paused = True
                        self.frozen_pos = max(0.0, min(
                            (self.last_heartbeat - self.started) * 1000.0, float(dur)))

    def snapshot(self):
        with self.lock:
            dur = self.meta.get("duration", 0) or 0
            guid = self.meta.get("guid", "")
            now = time.time()
            elapsed = int((now - self.started) * 1000) if self.started else 0
            paused = self.paused or (bool(dur) and elapsed >= dur)
            pos = int(self.frozen_pos) if self.paused else (
                max(0, min(elapsed, dur)) if dur else max(0, elapsed))
            if dur:
                pos = max(0, min(pos, dur))
            return {
                "playing": bool(self.meta) and not paused,
                "paused": paused,
                "title": self.meta.get("title", ""),
                "artists": self.meta.get("artists", []),
                "album": self.meta.get("album", ""),
                "positionMs": pos,
                "durationMs": dur,
                "startedAt": int(self.started * 1000) if self.started else None,
                "cover": self.meta.get("cover", ""),
                "accent": self.accent,
                "guid": guid,
                "rev": self.rev,
                "cues": self.cues,
                "error": self.error,
                "source": "heartbeat" if self.heartbeat_seen else "clock",
            }

class AgentWatch:
    def __init__(self):
        self.cache = {}

    def summarize_file(self, path, mtime, size):
        key = (path, mtime, size)
        cached = self.cache.get(path)
        if cached and cached[0] == key:
            return cached[1]
        try:
            raw = subprocess.check_output(["zstd", "-dc", path], stderr=subprocess.DEVNULL)
        except (OSError, subprocess.CalledProcessError):
            return cached[1] if cached else None
        title = model = last_tool = ""
        open_tools, turn_open, step_open, error = set(), False, False, False
        turn_started, saw_turn = None, False
        for line in raw.splitlines():
            if not line.strip():
                continue
            try:
                event = json.loads(line)
            except json.JSONDecodeError:
                continue
            etype = event.get("type") or ""
            data = event.get("data") if isinstance(event.get("data"), dict) else {}
            if etype == "session/title":
                title = str(data.get("title") or "")[:40]
            elif etype == "request/context":
                model = str(data.get("model") or "")[:48]
            elif etype == "turn/start":
                saw_turn, turn_open, step_open = True, True, False
                open_tools.clear()
                error = False
                turn_started = event.get("time")
            elif etype in ("turn/end", "turn/finish", "turn/complete", "turn/cancel"):
                turn_open, step_open = False, False
                open_tools.clear()
            elif etype == "step/start":
                step_open = True
            elif etype == "step/end":
                step_open = False
            elif etype == "tool/call":
                open_tools.add(data.get("callId") or data.get("id") or len(open_tools))
                last_tool = str(data.get("name") or "")
            elif etype == "tool/result":
                open_tools.discard(data.get("callId") or data.get("id"))
            elif etype == "job/settled":
                if str(data.get("status") or "").lower() in ("error", "failed", "fail", "cancelled", "canceled"):
                    error = True
            elif etype.endswith("/error") or etype in ("error", "turn/error"):
                error = True
        summary = {"title": title, "model": model, "lastTool": last_tool,
                   "openTools": len(open_tools), "turnOpen": turn_open, "stepOpen": step_open,
                   "error": error, "turnStarted": turn_started, "sawTurn": saw_turn}
        self.cache[path] = (key, summary)
        if len(self.cache) > 80:
            self.cache.clear()
        return summary

    def snapshot(self):
        found = []
        if not SESSIONS or not os.path.isdir(SESSIONS):
            return {"state": "unavailable", "label": STATE_LABEL["unavailable"],
                    "detail": "未找到 DSH 会话目录，请检查 DSH 安装或授权目录",
                    "title": "没有连接数据源", "model": "DeepSeek", "elapsed": 0,
                    "age": 0, "sessions": []}
        try:
            workspaces = os.listdir(SESSIONS)
        except OSError:
            return {"state": "unavailable", "label": STATE_LABEL["unavailable"],
                    "detail": "无法读取 DSH 会话目录，请检查数据目录权限",
                    "title": "没有连接数据源", "model": "DeepSeek", "elapsed": 0,
                    "age": 0, "sessions": []}
        if os.path.isdir(SESSIONS):
            for ws in workspaces:
                base = os.path.join(SESSIONS, ws)
                if not os.path.isdir(base):
                    continue
                leaf = decode_ws(ws)
                try:
                    names = os.listdir(base)
                except OSError:
                    continue
                for name in names:
                    if not name.startswith("session-"):
                        continue
                    path = os.path.join(base, name, "session.v4.jsonl.zstd")
                    if not os.path.isfile(path):
                        continue
                    try:
                        st = os.stat(path)
                    except OSError:
                        continue
                    found.append((st.st_mtime, st.st_size, path, name, leaf))
        found.sort(reverse=True)
        now = time.time()
        cards = []
        for mtime, size, path, name, leaf in found[:8]:
            age = now - mtime
            if age > 6 * 3600 and cards:
                continue
            summary = self.summarize_file(path, mtime, size) or {}
            state = classify(summary, age)
            cards.append({
                "id": name[-8:], "title": summary.get("title") or leaf or "未命名会话",
                "workspace": leaf, "state": state, "label": STATE_LABEL[state],
                "detail": detail_for(summary, state), "model": summary.get("model") or "DeepSeek",
                "age": int(age), "elapsed": elapsed_of(summary, mtime),
            })
            if len(cards) >= 4:
                break
        primary = cards[0] if cards else {
            "id": "", "title": "没有进行中的会话", "workspace": "", "state": "idle",
            "label": "待命", "detail": "智能体空闲", "model": "DeepSeek", "age": 0, "elapsed": 0}
        if primary["age"] > 20 * 60 and primary["state"] in ("waiting", "done", "idle"):
            primary = dict(primary, state="idle", label="待命", detail="最近没有新的工作")
        return {"state": primary["state"], "label": primary["label"], "detail": primary["detail"],
                "title": primary["title"], "model": primary["model"], "elapsed": primary["elapsed"],
                "age": primary["age"], "sessions": cards}


def classify(summary, age):
    if not summary or not summary.get("sawTurn"):
        return "idle" if age > 120 else "waiting"
    if summary.get("error") and age < 180:
        return "error"
    if summary.get("turnOpen") and age < 30 * 60:
        return "working" if summary.get("openTools") else "thinking"
    if age < 70:
        return "done"
    if age < 20 * 60:
        return "waiting"
    return "idle"


def detail_for(summary, state):
    label = tool_label(summary.get("lastTool"))
    if state == "error":
        return "上一步没有顺利完成"
    if state == "working" and label:
        return label
    if state == "thinking":
        return label or "正在组织回复"
    if state == "done":
        return "这一轮已经做完"
    if state == "waiting":
        return "等你的下一条消息"
    return "智能体空闲"


def elapsed_of(summary, mtime):
    started = summary.get("turnStarted")
    if isinstance(started, (int, float)) and started > 10 ** 12:
        return max(0, int(time.time() - started / 1000))
    if isinstance(started, (int, float)) and started > 10 ** 9:
        return max(0, int(time.time() - started))
    return max(0, int(time.time() - mtime))


class Metrics:
    def __init__(self):
        self.cpu = None
        self.net = None
        self.net_at = None

    def sample(self):
        rx, tx = self._net()
        return {"cpu": self._cpu(), "cpuTemp": self._temp(), **self._mem(), **self._disks(),
                "netRx": rx, "netTx": tx,
                "load": self._load(), "uptime": self._uptime(), "cores": os.cpu_count() or 2,
                "gpuNote": "核显 HD Graphics，系统没有提供占用率"}

    def _cpu(self):
        parts = read_text("/proc/stat").splitlines()[0].split()[1:]
        nums = [int(x) for x in parts[:8]] if len(parts) >= 4 else []
        if len(nums) < 4:
            return 0
        idle = nums[3] + (nums[4] if len(nums) > 4 else 0)
        total, prev = sum(nums), self.cpu
        self.cpu = (total, idle)
        if not prev or total <= prev[0]:
            return 0
        dt, di = total - prev[0], idle - prev[1]
        return round(max(0.0, min(100.0, (dt - di) * 100.0 / dt)), 1)

    def _mem(self):
        info = {}
        for line in read_text("/proc/meminfo").splitlines():
            key, _, rest = line.partition(":")
            try:
                info[key] = int(rest.strip().split()[0])
            except (ValueError, IndexError):
                pass
        total = info.get("MemTotal", 1)
        used = max(0, total - info.get("MemAvailable", 0))
        st, sf = info.get("SwapTotal", 0), info.get("SwapFree", 0)
        return {"mem": round(used * 100 / total, 1),
                "memUsed": round(used / 1048576, 2), "memTotal": round(total / 1048576, 2),
                "swap": round((st - sf) * 100 / st, 1) if st else 0}

    def _disks(self):
        out = {"disk": 0, "rootDisk": 0}
        try:
            text = subprocess.check_output(["df", "-P", "/", "/vol2"], text=True)
        except (OSError, subprocess.CalledProcessError):
            return out
        for line in text.splitlines()[1:]:
            parts = line.split()
            if len(parts) < 6:
                continue
            try:
                pct = int(parts[4].rstrip("%"))
            except ValueError:
                continue
            if parts[5] == "/":
                out["rootDisk"] = pct
            elif parts[5] == "/vol2":
                out["disk"] = pct
        return out

    def _temp(self):
        try:
            return round(int(read_text("/sys/class/thermal/thermal_zone2/temp")) / 1000.0, 1)
        except ValueError:
            return None

    def _net(self):
        rx = tx = 0
        for line in read_text("/proc/net/dev").splitlines():
            if ":" not in line:
                continue
            name, rest = line.split(":", 1)
            if name.strip() == "lo" or name.strip().startswith(("docker", "br-", "veth")):
                continue
            cols = rest.split()
            if len(cols) >= 9:
                rx += int(cols[0])
                tx += int(cols[8])
        now = time.time()
        prev, prev_at = self.net, self.net_at
        self.net, self.net_at = (rx, tx), now
        if not prev or not prev_at or now <= prev_at:
            return 0, 0
        span = now - prev_at
        return round(max(0, rx - prev[0]) / span), round(max(0, tx - prev[1]) / span)

    def _load(self):
        parts = read_text("/proc/loadavg").split()
        try:
            return [float(x) for x in parts[:3]]
        except ValueError:
            return []

    def _uptime(self):
        try:
            return int(float(read_text("/proc/uptime").split()[0]))
        except (ValueError, IndexError):
            return 0


HUB = {"agent": AgentWatch(), "metrics": Metrics(), "music": Music(),
       "lock": threading.Lock(), "snap": {}}


def refresh_loop():
    metrics_at = 0.0
    paths_at = 0.0
    cached_metrics = HUB["metrics"].sample()
    while True:
        started = time.time()
        if started - paths_at > 5.0:
            resolve_data_paths()
            paths_at = started
        try:
            HUB["music"].tick()
        except Exception as exc:  # noqa: BLE001
            HUB["music"].error = str(exc)[:120]
        if time.time() - metrics_at > 1.0:
            cached_metrics = HUB["metrics"].sample()
            metrics_at = time.time()
        with BALANCE_LOCK:
            balance = dict(BALANCE)
        snap = {
            "now": now_ms(),
            "ips": lan_ips(),
            "agent": HUB["agent"].snapshot(),
            "music": HUB["music"].snapshot(),
            "metrics": cached_metrics,
            "balance": balance,
        }
        with HUB["lock"]:
            HUB["snap"] = snap
        time.sleep(max(0.05, 0.5 - (time.time() - started)))


def snapshot():
    with HUB["lock"]:
        return dict(HUB["snap"]) or {
            "now": now_ms(), "ips": lan_ips(),
            "agent": {"state": "idle", "label": "待命", "detail": "正在连接", "title": "",
                      "model": "DeepSeek", "elapsed": 0, "age": 0, "sessions": []},
            "music": {"playing": False, "paused": True, "title": "", "artists": [], "album": "",
                      "positionMs": 0, "durationMs": 0, "rev": 0, "cues": [], "error": ""},
            "metrics": {"cpu": 0, "mem": 0, "disk": 0, "swap": 0, "rootDisk": 0, "cpuTemp": None,
                        "netRx": 0, "netTx": 0, "load": [], "uptime": 0, "cores": 2,
                        "gpuNote": "核显 HD Graphics，系统没有提供占用率"}}


class Handler(BaseHTTPRequestHandler):
    server_version = "AiboxDesk/2.0"
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        return

    def _headers(self, code, ctype, length=None):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        if length is not None:
            self.send_header("Content-Length", str(length))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()

    def _image(self, data, ctype):
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "private, max-age=86400")
        self.end_headers()
        self.wfile.write(data)

    def _json(self, code, obj):
        data = json.dumps(obj, ensure_ascii=False).encode()
        self._headers(code, "application/json; charset=utf-8", len(data))
        self.wfile.write(data)

    def _authed(self):
        header = self.headers.get("Authorization", "")
        token = header[7:].strip() if header.lower().startswith("bearer ") else ""
        return bool(token) and hmac.compare_digest(token, PAIR["token"])

    def do_OPTIONS(self):
        self._headers(204, "text/plain", 0)

    def do_GET(self):
        parsed = urlparse(self.path)
        path, qs = parsed.path, parse_qs(parsed.query)
        if path in ("/api/art", "/api/blur"):
            if not self._authed():
                self._json(401, {"ok": False, "error": "未配对"})
                return
            guid = (qs.get("guid") or [""])[0]
            if not re.fullmatch(r"[0-9a-fA-F]{8,64}", guid or ""):
                self._json(400, {"ok": False, "error": "bad guid"})
                return
            if path == "/api/art":
                src = cover_file(guid)
                if not src:
                    self._json(404, {"ok": False, "error": "no art"})
                    return
                with open(src, "rb") as fh:
                    data = fh.read()
                ctype = "image/webp" if data[:4] == b"RIFF" and data[8:12] == b"WEBP" else "image/jpeg"
                self._image(data, ctype)
                return
            src = blurred_cover(guid)
            if not src:
                self._json(404, {"ok": False, "error": "no art"})
                return
            with open(src, "rb") as fh:
                data = fh.read()
            self._image(data, "image/jpeg")
            return
        if path == "/api/state":
            if not self._authed():
                self._json(401, {"ok": False, "error": "未配对"})
                return
            self._json(200, snapshot())
            return
        if path == "/api/stream":
            if not self._authed():
                self._json(401, {"ok": False, "error": "未配对"})
                return
            self._stream()
            return
        self._json(404, {"ok": False, "error": "not found"})

    def _stream(self):
        peer = self.client_address[0] if self.client_address else "?"
        try:
            with open(os.path.join(DATA, "aurora.log"), "a", encoding="utf-8") as fh:
                fh.write("%s SSE open %s\n" % (time.strftime("%m-%d %H:%M:%S"), peer))
        except OSError:
            pass
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "keep-alive")
        self.send_header("X-Accel-Buffering", "no")
        self.end_headers()
        last_rev = -1
        last_beat = time.time()
        try:
            while True:
                snap = snapshot()
                music = dict(snap.get("music") or {})
                rev = music.get("rev")
                if rev == last_rev:
                    music.pop("cues", None)
                else:
                    last_rev = rev
                snap["music"] = music
                data = json.dumps(snap, ensure_ascii=False)
                self.wfile.write(("data: " + data + "\n\n").encode("utf-8"))
                self.wfile.flush()
                if time.time() - last_beat > 12:
                    self.wfile.write(b": beat\n\n")
                    self.wfile.flush()
                    last_beat = time.time()
                time.sleep(0.25)
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass
        try:
            with open(os.path.join(DATA, "aurora.log"), "a", encoding="utf-8") as fh:
                fh.write("%s SSE close %s\n" % (time.strftime("%m-%d %H:%M:%S"), peer))
        except OSError:
            pass

    def do_POST(self):
        parsed = urlparse(self.path)
        if parsed.path != "/api/pair":
            self._json(404, {"ok": False, "error": "not found"})
            return
        now = time.time()
        ip = self.client_address[0] if self.client_address else "?"
        with FAILS_LOCK:
            entry = FAILS["by_ip"].setdefault(ip, {"n": 0, "until": 0.0})
            if FAILS["global"]["until"] > now or entry["until"] > now:
                self._json(429, {"ok": False, "error": "试得太勤，等一会儿"})
                return
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(min(max(length, 0), 4096)) if length else b"{}"
        try:
            body = json.loads(raw.decode("utf-8") or "{}")
        except json.JSONDecodeError:
            body = {}
        submitted = str(body.get("code") or "").strip()
        if not hmac.compare_digest(submitted, str(PAIR["code"])):
            with FAILS_LOCK:
                g = FAILS["global"]
                g["n"] += 1
                entry["n"] += 1
                if g["n"] >= 20:
                    g["until"] = now + 300
                    g["n"] = 0
                if entry["n"] >= 5:
                    entry["until"] = now + 300
                    entry["n"] = 0
            self._json(403, {"ok": False, "error": "配对码不对"})
            return
        with FAILS_LOCK:
            FAILS["global"]["n"] = 0
            entry["n"] = 0
            entry["until"] = 0.0
        self._json(200, {"ok": True, "token": PAIR["token"], "name": "极光副屏"})

    def _setup_page(self):
        try:
            with open(os.path.join(STATIC, "setup.html"), "r", encoding="utf-8") as fh:
                page = fh.read()
        except OSError:
            self._json(500, {"ok": False, "error": "setup page missing"})
            return
        pair = load_pair()
        host = primary_lan_ip()
        ips = private_lan_ips() or [host]
        addresses = "<br>".join(
            "http://%s:%d" % (html_lib.escape(ip), PORT) for ip in ips)
        code = html_lib.escape(str(pair.get("code", "")))
        page = (page.replace("{{CODE}}", code)
                    .replace("{{HOST}}", html_lib.escape(host))
                    .replace("{{ADDRESSES}}", addresses)
                    .replace("{{PORT}}", str(PORT))
                    .replace("{{VERSION}}", html_lib.escape(APP_VERSION))
                    .replace("{{PREFIX}}", html_lib.escape(GATEWAY_PREFIX)))
        data = page.encode("utf-8")
        self._headers(200, "text/html; charset=utf-8", len(data))
        self.wfile.write(data)

    def _download_apk(self):
        if os.path.isfile(APK_PATH):
            with open(APK_PATH, "rb") as fh:
                data = fh.read()
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Content-Disposition", 'attachment; filename="aurora-desk.apk"')
            self.send_header("Cache-Control", "no-cache")
            self.end_headers()
            self.wfile.write(data)
            return
        self.send_response(302)
        self.send_header("Location", APK_URL)
        self.end_headers()

class GatewayHandler(Handler):
    """飞牛统一网关：只接受平台登录后的管理员请求（X-Trim-Userid / X-Trim-Isadmin）。"""

    def _gateway_user(self):
        user = (self.headers.get("X-Trim-Userid") or "").strip()
        if not user:
            return ""
        if (self.headers.get("X-Trim-Isadmin") or "").strip().lower() != "true":
            return ""
        allowed = [x.strip() for x in AURORA_ALLOWED_USERS.split(",") if x.strip()]
        if allowed and user not in allowed:
            return ""
        return user

    def _strip_prefix(self):
        prefix = GATEWAY_PREFIX
        if not prefix:
            return True
        if self.path in (prefix, prefix + "/"):
            self.path = "/"
            return True
        if self.path.startswith(prefix + "/"):
            self.path = self.path[len(prefix):]
            return True
        if self.path.startswith(prefix + "?"):
            self.path = "/" + self.path[len(prefix):]
            return True
        # 网关可能已经剥离前缀；只接受明确的本地路径
        return True

    def do_GET(self):
        if not self._gateway_user():
            self._json(403, {"ok": False, "error": "需要飞牛管理员登录"})
            return
        if not self._strip_prefix():
            self._json(404, {"ok": False, "error": "not found"})
            return
        if self.path in ("/", "/setup", "/setup/"):
            self._setup_page()
            return
        if self.path == "/download/apk":
            self._download_apk()
            return
        super().do_GET()

    def do_POST(self):
        if not self._gateway_user():
            self._json(403, {"ok": False, "error": "需要飞牛管理员登录"})
            return
        if not self._strip_prefix():
            self._json(404, {"ok": False, "error": "not found"})
            return
        super().do_POST()


class ThreadingUnixHTTPServer(socketserver.ThreadingMixIn, socketserver.UnixStreamServer):
    daemon_threads = True


def main():
    threading.Thread(target=balance_loop, name="aurora-balance", daemon=True).start()
    threading.Thread(target=refresh_loop, name="aurora-refresh", daemon=True).start()

    if AURORA_SOCKET:
        if os.path.exists(AURORA_SOCKET):
            os.unlink(AURORA_SOCKET)
        gateway = ThreadingUnixHTTPServer(AURORA_SOCKET, GatewayHandler)
        os.chmod(AURORA_SOCKET, 0o666)
        threading.Thread(target=gateway.serve_forever, name="aurora-gateway", daemon=True).start()
        print("aurora-desk gateway %s" % AURORA_SOCKET, flush=True)

    servers = []
    for host in bind_hosts():
        try:
            srv = ThreadingHTTPServer((host, PORT), Handler)
            srv.daemon_threads = True
            threading.Thread(target=srv.serve_forever, name="aurora-lan", daemon=True).start()
            servers.append(srv)
            print("aurora-desk API listening on %s:%d" % (host, PORT), flush=True)
        except OSError as exc:
            print("bind %s:%d failed: %s" % (host, PORT, exc), flush=True)
    if not servers:
        raise RuntimeError("no LAN address available for API")
    while True:
        time.sleep(1)


if __name__ == "__main__":
    main()
