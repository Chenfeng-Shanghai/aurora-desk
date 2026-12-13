#!/usr/bin/env python3
"""极光副屏服务：智能体状态 + 飞牛音乐（含暂停）+ 本机性能。

以 root 运行：直接读飞牛音乐 SQLite，并用 ss 观察音频流活动。
"""
import html as html_lib
import json
import os
import re
import secrets
import sqlite3
import shutil
import subprocess
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

ROOT = os.path.dirname(os.path.abspath(__file__))
STATIC = os.path.join(ROOT, "static")
ASSETS = os.path.join(ROOT, "assets")
DATA = os.environ.get("AURORA_DATA") or os.path.join(ROOT, "data")
PAIR_PATH = os.path.join(DATA, "pair.json")
SESSIONS = os.environ.get("AURORA_SESSIONS", "/vol2/@apphome/fn-deepseek-harness/sessions")
MUSIC_DB = os.environ.get("AURORA_MUSIC_DB", "/usr/local/apps/@appdata/trim.music/db/music.db")
LYRIC_DIR = os.environ.get("AURORA_LYRIC_DIR", "/vol2/@appmeta/trim.music/lyric-sqlite")
COVER_DIR = os.environ.get("AURORA_COVER_DIR", "/vol2/@appmeta/trim.music/cover/album")
CACHE_DIR = os.path.join(DATA, "cache")
PORT = int(os.environ.get("AURORA_PORT", "8791"))
APP_VERSION = os.environ.get("AURORA_VERSION", "5.0.1")
APK_PATH = os.path.join(STATIC, "download", "aurora-desk.apk")
APK_URL = os.environ.get(
    "AURORA_APK_URL",
    "https://github.com/Chenfeng-Shanghai/aurora-desk/releases/download/v5.0.0/aurora-desk-5.0.0.apk")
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
    "done": "已完成", "error": "出错了", "idle": "待命",
}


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
    data = {"code": "%06d" % secrets.randbelow(1000000),
            "token": secrets.token_urlsafe(24), "createdAt": now_ms()}
    tmp = PAIR_PATH + ".tmp"
    with open(tmp, "w", encoding="utf-8") as fh:
        json.dump(data, fh, ensure_ascii=False, indent=1)
    os.replace(tmp, PAIR_PATH)
    os.chmod(PAIR_PATH, 0o600)
    return data


PAIR = load_pair()
FAILS = {"n": 0, "until": 0.0}
PLAY_REPORT = {"guid": "", "title": "", "paused": True, "pos": 0, "dur": 0,
               "recv": 0.0, "href": "", "src": ""}
BALANCE_LOCK = threading.Lock()
BALANCE = {"ok": False, "currency": "CNY", "total": 0.0, "granted": 0.0,
           "topped": 0.0, "available": False, "updated": 0, "error": "加载中"}
KEY_FILE = os.path.join(DATA, "deepseek.key")
ADB_BIN = os.environ.get("AURORA_ADB") or shutil.which("adb") or "adb"
ADB_CONF = os.path.join(DATA, "media_adb.json")


def lan_ips():
    ips = []
    try:
        out = subprocess.check_output(["ip", "-4", "-o", "addr", "show"], text=True)
    except (OSError, subprocess.CalledProcessError):
        return ["192.168.0.8"]
    for line in out.splitlines():
        parts = line.split()
        if len(parts) < 4 or parts[2] != "inet":
            continue
        ip = parts[3].split("/")[0]
        if ip.startswith(("127.", "172.", "198.18.")):
            continue
        ips.append(ip)
    return ips or ["192.168.0.8"]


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


def parse_media_session(text, package=""):
    blocks = []
    cur = None
    for line in text.splitlines():
        if "package=" in line:
            if cur:
                blocks.append(cur)
            cur = [line]
        elif cur is not None:
            cur.append(line)
    if cur:
        blocks.append(cur)
    chosen = None
    for block in blocks:
        body = "\n".join(block)
        pm = re.search(r"package=([\w.]+)", body)
        pkg = pm.group(1) if pm else ""
        sm = re.search(r"state=PlaybackState \{state=(\d+)(?:, position=(-?\d+))?", body)
        if not sm:
            continue
        state = int(sm.group(1))
        pos = int(sm.group(2) or 0)
        tm = re.search(r"(?:^|[\s,{])title=([^,}\n]+)", body)
        title = tm.group(1).strip() if tm else ""
        item = {"package": pkg, "state": state, "pos": max(0, pos),
                "paused": state != 3, "title": title}
        if package:
            if pkg == package:
                return item
            continue
        if state in (2, 3):
            return item
    return None


def adb_media_loop():
    last_sig = None
    while True:
        try:
            conf = {}
            if os.path.isfile(ADB_CONF):
                with open(ADB_CONF, "r", encoding="utf-8") as fh:
                    conf = json.load(fh)
            if not conf.get("enabled") or not conf.get("serial"):
                time.sleep(3)
                continue
            serial = str(conf.get("serial"))
            package = str(conf.get("package") or "")
            if not os.path.isfile(ADB_BIN):
                time.sleep(10)
                continue
            proc = subprocess.run([ADB_BIN, "-s", serial, "shell", "dumpsys", "media_session"],
                                  capture_output=True, text=True, timeout=6)
            parsed = parse_media_session(proc.stdout or "", package)
            if parsed and parsed.get("title"):
                PLAY_REPORT.update(guid="", title=parsed["title"], paused=parsed["paused"],
                                   pos=parsed["pos"],
                                   dur=PLAY_REPORT.get("dur", 0), recv=time.time())
                sig = (parsed["title"], parsed["paused"], parsed["pos"] // 2000)
                if sig != last_sig:
                    last_sig = sig
        except Exception:  # noqa: BLE001
            pass
        time.sleep(1.2)


def norm_title(value):
    return re.sub(r"[\s\-_/·.,，。'\"()（）\[\]]+", "", str(value or "")).lower()


def report_debug():
    rep = PLAY_REPORT
    return {
        "ageMs": int((time.time() - rep["recv"]) * 1000) if rep["recv"] else -1,
        "guid": rep.get("guid", ""),
        "title": rep.get("title", ""),
        "paused": rep.get("paused", True),
        "pos": rep.get("pos", 0),
        "href": rep.get("href", "")[:160],
        "src": rep.get("src", "")[:120],
    }


def report_matches(rep, meta):
    if not rep:
        return False, False
    if rep.get("force"):
        return True, bool(rep.get("paused"))
    guid = meta.get("guid", "")
    aguid = meta.get("aguid", "")
    if rep.get("guid") and rep.get("guid") in (guid, aguid):
        return True, bool(rep.get("paused"))
    title = norm_title(meta.get("title", ""))
    rtitle = norm_title(rep.get("title", ""))
    if title and rtitle and (rtitle in title or title in rtitle):
        return True, bool(rep.get("paused"))
    return False, False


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
    for suffix in (size, "w400", "w160", ""):
        name = guid + ("_" + suffix + ".jpg" if suffix else "")
        path = os.path.join(COVER_DIR, guid[:2], name)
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
    """按播放记录时间推算位置；放完即暂停。"""

    def __init__(self):
        self.lock = threading.Lock()
        self.meta = {}
        self.cues = []
        self.rev = 0
        self.track_id = None
        self.stamp = None
        self.started = None
        self.error = ""
        self.accent = "#7FD7FF"
        self.lyric_cache = {}

    def _query(self):
        con = sqlite3.connect("file:%s?mode=ro" % MUSIC_DB, uri=True, timeout=2)
        con.row_factory = sqlite3.Row
        try:
            row = con.execute(
                """
                select h.track_id, h.updated_at, t.guid as tguid, t.title, t.duration_ms, al.name as album,
                       t.cover_guid as tcover, al.cover_guid as acover,
                       (select l.stored_guid from lyric l where l.track_id=t.id order by l.id desc limit 1) as lyric_guid
                from play_history h
                join track t on t.id = h.track_id
                left join album al on al.id = t.album_id
                where h.user_id = (select id from user where name='admin' order by id limit 1)
                order by h.updated_at desc limit 1
                """
            ).fetchone()
            if not row:
                return None
            artists = [r[0] for r in con.execute(
                """select a.name from track_artist ta join artist a on a.id=ta.artist_id
                   where ta.track_id=? order by ta.artist_order, ta.id""", (row["track_id"],))]
            return {"id": row["track_id"], "title": row["title"] or "", "album": row["album"] or "",
                    "artists": artists, "duration": int(row["duration_ms"] or 0),
                    "updated": row["updated_at"] or "", "lyric": row["lyric_guid"],
                    "guid": row["tguid"] or "",
                    "cover": row["tcover"] or row["acover"] or ""}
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
        try:
            data = self._query()
        except sqlite3.Error as exc:
            self.error = str(exc)[:120]
            return
        if not data:
            with self.lock:
                self.meta = {}
            return
        with self.lock:
            self.meta = data
            if data["id"] != self.track_id:
                self.track_id = data["id"]
                self.stamp = data["updated"]
                self.started = parse_ts(data["updated"])
                self.cues = self._lyric(data["lyric"], data["id"])
                self.accent = accent_of(data.get("cover", "")) or "#7FD7FF"
                self.rev += 1
            elif data["updated"] != self.stamp:
                # 同一首又播了一次，歌词从头开始
                self.stamp = data["updated"]
                self.started = parse_ts(data["updated"])
                self.rev += 1

    def snapshot(self):
        with self.lock:
            dur = self.meta.get("duration", 0) or 0
            guid = self.meta.get("guid", "")
            rep = PLAY_REPORT
            now = time.time()
            matched, rep_paused = report_matches(rep, self.meta)
            fresh = matched and now - rep["recv"] < 6
            held_pause = matched and rep_paused
            if fresh or held_pause:
                # 播放器网页主动上报：暂停一直保持，播放时按上报位置外推
                paused = bool(rep["paused"])
                pos = rep["pos"] if paused else rep["pos"] + (now - rep["recv"]) * 1000
                pos = int(max(0, min(pos, dur if dur else pos)))
                return {
                    "playing": not paused,
                    "paused": paused,
                    "title": self.meta.get("title", ""),
                    "artists": self.meta.get("artists", []),
                    "album": self.meta.get("album", ""),
                    "positionMs": pos,
                    "durationMs": dur or rep["dur"],
                    "startedAt": None,
                    "cover": self.meta.get("cover", ""),
                    "accent": self.accent,
                    "guid": guid,
                    "rev": self.rev,
                    "cues": self.cues,
                    "error": self.error,
                    "source": "player",
                    "report": report_debug(),
                }
            elapsed = int((now - self.started) * 1000) if self.started else 0
            pos = max(0, min(elapsed, dur)) if dur else max(0, elapsed)
            paused = bool(dur) and elapsed >= dur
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
                "source": "clock",
                "report": report_debug(),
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
        if os.path.isdir(SESSIONS):
            for ws in os.listdir(SESSIONS):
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
    cached_metrics = HUB["metrics"].sample()
    while True:
        started = time.time()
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
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.send_header("Cross-Origin-Resource-Policy", "cross-origin")
        self.end_headers()

    def _image(self, data, ctype):
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "public, max-age=86400")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.wfile.write(data)

    def _json(self, code, obj):
        data = json.dumps(obj, ensure_ascii=False).encode()
        self._headers(code, "application/json; charset=utf-8", len(data))
        self.wfile.write(data)

    def _authed(self, qs):
        header = self.headers.get("Authorization", "")
        token = header[7:].strip() if header.lower().startswith("bearer ") else ""
        if not token:
            token = (qs.get("token") or [""])[0]
        return token == PAIR["token"]

    def do_OPTIONS(self):
        self._headers(204, "text/plain", 0)

    def do_GET(self):
        parsed = urlparse(self.path)
        path, qs = parsed.path, parse_qs(parsed.query)
        if path == "/api/hello":
            self._json(200, {"ok": True, "name": "极光副屏", "ips": lan_ips(), "port": PORT})
            return
        if path in ("/api/art", "/api/blur"):
            if not self._authed(qs):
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
            if not self._authed(qs):
                self._json(401, {"ok": False, "error": "未配对"})
                return
            self._json(200, snapshot())
            return
        if path == "/api/stream":
            if not self._authed(qs):
                self._json(401, {"ok": False, "error": "未配对"})
                return
            self._stream()
            return
        if path == "/player.js":
            try:
                with open(os.path.join(STATIC, "player.js"), "rb") as fh:
                    data = fh.read()
            except OSError:
                self._json(404, {"ok": False, "error": "missing"})
                return
            self.send_response(200)
            self.send_header("Content-Type", "text/javascript; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-cache")
            self.send_header("Cross-Origin-Resource-Policy", "cross-origin")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.end_headers()
            self.wfile.write(data)
            return
        if path in ("/setup", "/admin"):
            self._setup_page()
            return
        if path == "/download/apk":
            self._download_apk()
            return
        if path in ("/", "/index.html"):
            self._file(os.path.join(STATIC, "index.html"), "text/html; charset=utf-8")
            return
        for prefix, folder in (("/static/", STATIC), ("/assets/", ASSETS)):
            if path.startswith(prefix):
                name = os.path.basename(path)
                self._file(os.path.join(folder, name), mime_of(name))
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
        if parsed.path == "/api/play":
            length = int(self.headers.get("Content-Length") or 0)
            raw = self.rfile.read(min(max(length, 0), 4096)) if length else b"{}"
            try:
                body = json.loads(raw.decode("utf-8", "replace") or "{}")
            except json.JSONDecodeError:
                body = {}
            guid = str(body.get("guid") or "")[:64]
            title = str(body.get("title") or "")[:120]
            href = str(body.get("href") or "")[:300]
            src = str(body.get("src") or "")[:300]
            hello = bool(body.get("hello"))
            if guid or title or hello:
                try:
                    pos = max(0, int(body.get("positionMs") or 0))
                    dur = max(0, int(body.get("durationMs") or 0))
                except (TypeError, ValueError):
                    pos, dur = 0, 0
                PLAY_REPORT.update(guid=guid, title=title, paused=bool(body.get("paused")),
                                   pos=pos, dur=dur, recv=time.time(), href=href, src=src)
            self._headers(204, "text/plain", 0)
            return
        if parsed.path == "/api/crash":
            length = int(self.headers.get("Content-Length") or 0)
            raw = self.rfile.read(min(max(length, 0), 65536)) if length else b""
            text = raw.decode("utf-8", "replace")
            os.makedirs(DATA, exist_ok=True)
            with open(os.path.join(DATA, "crash.log"), "a", encoding="utf-8") as fh:
                fh.write("\n===== %s =====\n%s\n" % (time.strftime("%Y-%m-%d %H:%M:%S"), text))
            self._json(200, {"ok": True})
            return
        if parsed.path != "/api/pair":
            self._json(404, {"ok": False, "error": "not found"})
            return
        now = time.time()
        if FAILS["until"] > now:
            self._json(429, {"ok": False, "error": "试得太勤，等一会儿"})
            return
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(min(length, 4096)) if length else b"{}"
        try:
            body = json.loads(raw.decode("utf-8") or "{}")
        except json.JSONDecodeError:
            body = {}
        if str(body.get("code") or "").strip() != PAIR["code"]:
            FAILS["n"] += 1
            if FAILS["n"] >= 8:
                FAILS["until"] = now + 60
                FAILS["n"] = 0
            self._json(403, {"ok": False, "error": "配对码不对"})
            return
        FAILS["n"] = 0
        self._json(200, {"ok": True, "token": PAIR["token"], "name": "极光副屏"})

    def _setup_page(self):
        try:
            with open(os.path.join(STATIC, "setup.html"), "r", encoding="utf-8") as fh:
                page = fh.read()
        except OSError:
            self._json(500, {"ok": False, "error": "setup page missing"})
            return
        pair = load_pair()
        requested = (self.headers.get("Host") or "").split(":")[0]
        if re.fullmatch(r"\d{1,3}(?:\.\d{1,3}){3}", requested):
            host = requested
        else:
            ips = lan_ips()
            host = ips[0] if ips else "NAS-IP"
        code = html_lib.escape(str(pair.get("code", "")))
        page = (page.replace("{{CODE}}", code)
                    .replace("{{HOST}}", html_lib.escape(host))
                    .replace("{{PORT}}", str(PORT))
                    .replace("{{VERSION}}", html_lib.escape(APP_VERSION)))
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

    def _file(self, path, content_type):
        if not os.path.isfile(path):
            self._json(404, {"ok": False, "error": "missing"})
            return
        with open(path, "rb") as fh:
            data = fh.read()
        self._headers(200, content_type, len(data))
        self.wfile.write(data)


def mime_of(name):
    ext = name.rsplit(".", 1)[-1].lower()
    return {"html": "text/html; charset=utf-8", "css": "text/css; charset=utf-8",
            "js": "text/javascript; charset=utf-8", "png": "image/png", "webp": "image/webp",
            "svg": "image/svg+xml", "jpg": "image/jpeg"}.get(ext, "application/octet-stream")


def main():
    threading.Thread(target=balance_loop, name="aurora-balance", daemon=True).start()
    threading.Thread(target=adb_media_loop, name="aurora-adb-media", daemon=True).start()
    threading.Thread(target=refresh_loop, name="aurora-refresh", daemon=True).start()
    server = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    server.daemon_threads = True
    print("aurora-desk listening on 0.0.0.0:%d" % PORT, flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
