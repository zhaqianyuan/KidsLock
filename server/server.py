"""题库后台 Python 服务端。

主要职责：
- 提供 /online-qbank 管理页面和共享静态资源；
- 提供题库读写、单题保存/删除、学科管理接口；
- 提供 JSON/Excel 导入导出；
- 提供在线掌握度记录接口。

部署方式：
- 普通部署：server.py + shared/ 目录；
- 单文件部署：构建脚本把 shared/ 资源写入 EMBEDDED_ASSETS。
"""

import json, random, os, sys, threading, tempfile, io, re, base64, time, datetime, socket, subprocess, shutil, ipaddress, zipfile, http.client, hashlib, hmac, secrets, platform
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
from html import escape as _html_escape

try:
    import openpyxl
    from openpyxl import Workbook, load_workbook
    from openpyxl.styles import Font, PatternFill, Alignment, Border, Side
    from openpyxl.utils import get_column_letter
    HAS_OPENPYXL = True
except ImportError:
    HAS_OPENPYXL = False

try:
    import ping3
    HAS_PING3 = True
except ImportError:
    ping3 = None
    HAS_PING3 = False

DIR = os.path.dirname(os.path.abspath(__file__))
BANK = os.path.abspath(os.path.join(DIR, "questions.json"))
BANK_BAK = os.path.abspath(os.path.join(DIR, "questions.json.bak"))
ADMIN_AUTH_FILE = os.path.abspath(os.path.join(DIR, "admin_auth.json"))
ADMIN_STATE_FILE = os.path.abspath(os.path.join(DIR, "admin_state.json"))
RESET_PASSWORD_MARKER = os.path.abspath(os.path.join(DIR, "RESET_ADMIN_PASSWORD"))
DEFAULT_ADMIN_PASSWORD = "admin"
ADMIN_PASSWORD_MIN = 8
SESSION_TTL_MS = 12 * 60 * 60 * 1000
LOGIN_FILE = os.path.abspath(os.path.join(DIR, "login_fails.json"))

# 操作审计（append-only JSONL，按天切分）
AUDIT_DIR = os.path.abspath(os.path.join(DIR, "audit"))
AUDIT_KEEP_DAYS = 90
AUDIT_MAX_BYTES = 100 * 1024 * 1024
AUDIT_LOCK = threading.Lock()
_AUDIT_LAST_CLEAN_DAY = ""

# 登录限速（与 App 侧 Web 登录保持同一套策略，见 DECISIONS D-12）
LOGIN_WINDOW_MS = 5 * 60 * 1000
LOGIN_MAX_FAILS = 5
LOGIN_GLOBAL_KEY = "__global__"
LOGIN_GLOBAL_MAX_FAILS = 20
LOGIN_BASE_LOCK_MS = 60 * 1000
LOGIN_MAX_LOCK_MS = 30 * 60 * 1000

# 字段级长度上限（App 与 NAS 两侧保持一致，见 DECISIONS D-10）
MAX_LEN_ID = 64
MAX_LEN_SUBJECT = 32
MAX_LEN_EDITION = 32
MAX_LEN_UNIT = 64
MAX_LEN_KNOWLEDGE = 64
MAX_LEN_STEM = 2000
MAX_LEN_OPTION = 200
MAX_OPTIONS = 12
MAX_LEN_EXPLANATION = 4000
FIELD_LABELS = {
    "id": "ID",
    "subject": "学科",
    "edition": "版本",
    "unit": "单元",
    "knowledge": "知识点",
    "stem": "题目",
    "options": "选项",
    "explanation": "解析",
    "name": "学科名称",
    "prefix": "缩写词",
}

# HTTP 防护上限：按请求路由限制 body，避免未认证大请求耗尽内存/线程。
MAX_CONNECTIONS = int(os.environ.get("KIDSLOCK_MAX_CONNECTIONS", "64"))
# HTTP/1.1 keep-alive 下空闲连接会占住 worker：默认 8 时两台终端同时访问会排队卡死，
# 实测 32 可覆盖“电脑 + 手机 + 若干预连接”的并发（可用环境变量覆盖）。
MAX_WORKERS = int(os.environ.get("KIDSLOCK_MAX_WORKERS", "32"))
MAX_REQUEST_LINE_BYTES = 2 * 1024
MAX_HEADER_LINE_BYTES = 8 * 1024
MAX_HEADER_BYTES = 16 * 1024
MAX_HEADER_COUNT = 100
# /api/next 单次最多返回的题量：客户端最大请求 400（挑战 100 题 ×4），留 500 上限
MAX_NEXT_COUNT = 500
MAX_BODY_DEFAULT = 256 * 1024
MAX_BODY_IMPORT = 32 * 1024 * 1024
MAX_BODY_DEVICE = 16 * 1024
MAX_BODY_SUBJECT = 64 * 1024
MAX_BODY_QUESTION = 256 * 1024
MAX_XLSX_UNCOMPRESSED = 128 * 1024 * 1024

# R-08：默认不 fsync 审计；设 KIDSLOCK_AUDIT_FSYNC=1 恢复每条强持久化。
AUDIT_FSYNC = os.environ.get("KIDSLOCK_AUDIT_FSYNC", "0") == "1"

# 设备刷新只允许连接这些网段；多网段环境可通过环境变量追加。
DEFAULT_DEVICE_ALLOWED_CIDRS = (
    "10.0.0.0/8,172.16.0.0/12,192.168.0.0/16,100.64.0.0/10,fc00::/7")
DEVICE_ALLOWED_CIDRS = [
    item.strip() for item in os.environ.get(
        "KIDSLOCK_ALLOWED_DEVICE_CIDRS", DEFAULT_DEVICE_ALLOWED_CIDRS).split(",")
    if item.strip()
]
DEVICE_ALLOWED_NETS = []
for item in DEVICE_ALLOWED_CIDRS:
    try:
        DEVICE_ALLOWED_NETS.append(ipaddress.ip_network(item, strict=False))
    except ValueError:
        pass


def _split_host_port(raw_host, server_port):
    """拆分 Host 头为 (host, port)；端口缺省取本次请求端口。

    支持 [::1]:8089 / [::1] / host:port / host 四种写法（复审 R-09）。
    解析失败返回 (None, None)。
    """
    raw_host = (raw_host or "").strip()
    if not raw_host:
        return None, None
    port_text = ""
    if raw_host.startswith("["):
        end = raw_host.find("]")
        if end < 0:
            return None, None
        host = raw_host[1:end]
        rest = raw_host[end + 1:]
        if rest.startswith(":"):
            port_text = rest[1:]
        elif rest:
            return None, None
    else:
        host, _, port_text = raw_host.partition(":")
    host = host.lower()
    if not host:
        return None, None
    if port_text:
        try:
            port = int(port_text)
        except ValueError:
            return None, None
    else:
        try:
            port = int(server_port or 80)
        except (TypeError, ValueError):
            port = 80
    return host, port


def _is_allowed_device_ip(ip):
    try:
        addr = ipaddress.ip_address(str(ip or "").strip())
    except ValueError:
        return False
    if addr.is_unspecified or addr.is_loopback or addr.is_multicast:
        return False
    if addr.is_link_local:
        return False
    return any(addr.version == net.version and addr in net
               for net in DEVICE_ALLOWED_NETS)


def _web_refresh_port(rec):
    return int(rec.get("web_port") or 0) or int(rec.get("manual_port") or 0) or 8080


def _validate_device_refresh(rec):
    """刷新前置校验（不联网）：把明显错误留在请求线程里同步返回（复审 R-12）。"""
    ip = str(rec.get("ip") or "").strip()
    if not _is_allowed_device_ip(ip):
        raise DeviceError("REFRESH_IP_DENIED")
    if not _as_bool(rec.get("web_enabled")):
        raise DeviceError("REFRESH_WEB_OFF")
    if not _as_bool(rec.get("web_listening")):
        raise DeviceError("REFRESH_WEB_NOT_LISTENING")
    token = str(rec.get("web_refresh_token") or "").strip()
    if not token:
        raise DeviceError("REFRESH_UNSUPPORTED")


def _request_device_refresh(rec):
    _validate_device_refresh(rec)
    ip = str(rec.get("ip") or "").strip()
    token = str(rec.get("web_refresh_token") or "").strip()
    port = _web_refresh_port(rec)
    conn = None
    try:
        conn = http.client.HTTPConnection(ip, port, timeout=3)
        conn.request("POST", "/api/app/refresh", body=b"",
                     headers={"X-KidsLock-Device-Token": token,
                              "Connection": "close"})
        resp = conn.getresponse()
        try:
            resp.read(1024)
        except Exception:
            pass
        if not 200 <= resp.status < 300:
            raise DeviceError("REFRESH_FAILED", detail="HTTP %d" % resp.status)
    except DeviceError:
        raise
    except Exception as e:
        raise DeviceError("REFRESH_FAILED", detail=e)
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass



def _run_device_refresh_async(key, rec):
    """后台刷新：3 秒外呼不占用 HTTP worker（复审 R-12）。"""
    try:
        _request_device_refresh(rec)
        with DEVICES_LOCK:
            current = DEVICES.get(key)
            if current:
                current["last_refresh_request_at"] = _now_ms()
                current["last_refresh_error"] = ""
                _save_devices_unlocked()
    except Exception as e:
        try:
            with DEVICES_LOCK:
                current = DEVICES.get(key)
                if current:
                    current["last_refresh_error"] = getattr(e, "code", "") or "REFRESH_FAILED"
                    _save_devices_unlocked()
        except Exception:
            pass
        sys.stderr.write("[DEVICE_REFRESH] %s: %s\n" % (key, e))


def _human_bytes(n):
    if n >= 1024 * 1024:
        return "%dMB" % (n // (1024 * 1024))
    if n >= 1024:
        return "%dKB" % (n // 1024)
    return "%dB" % n


class HeaderTooLarge(Exception):
    pass


class BodyError(Exception):
    def __init__(self, status, code, message):
        super().__init__(message)
        self.status = status
        self.code = code
        self.message = message


class LimitedHeaderReader:
    """限制请求头单行、总字节和数量的 rfile 包装。"""

    def __init__(self, fp, max_line, max_total, max_count):
        self.fp = fp
        self.max_line = max_line
        self.max_total = max_total
        self.max_count = max_count
        self.total = 0
        self.count = 0

    def readline(self, size=-1):
        limit = self.max_line + 1
        if size is not None and size >= 0:
            limit = min(limit, size)
        line = self.fp.readline(limit)
        if len(line) > self.max_line:
            raise HeaderTooLarge()
        self.total += len(line)
        if self.total > self.max_total:
            raise HeaderTooLarge()
        if line not in (b"\r\n", b"\n", b""):
            self.count += 1
            if self.count > self.max_count:
                raise HeaderTooLarge()
        return line

    def read(self, size=-1):
        data = self.fp.read(size)
        return data


def _detect_version():
    """优先使用发布时注入的 VERSION 文件，开发环境回退 dev。"""
    env = os.environ.get("KIDSLOCK_VERSION", "").strip()
    if env:
        return env
    try:
        with open(os.path.join(DIR, "VERSION"), encoding="utf-8") as f:
            value = f.read().strip()
            if value:
                return value
    except Exception:
        pass
    return "dev"


VERSION = _detect_version()


# ==================== 路径与静态资源 ====================
def _asset_path(name):
    """按 server.py 同目录、shared/、../shared/ 的顺序查找共享资源。"""
    candidates = (
        os.path.join(DIR, name),
        os.path.join(DIR, "shared", name),
        os.path.join(DIR, "..", "shared", name),
    )
    for candidate in candidates:
        if os.path.exists(candidate):
            return os.path.abspath(candidate)
    return os.path.abspath(candidates[2])


ADMIN_CSS = _asset_path("admin.css")
ADMIN_COMMON = _asset_path("admin-common.js")
ADMIN_CORE = _asset_path("admin-core.js")
ADMIN_PAGE = _asset_path("admin-page.js")
ADMIN_PAGE_HTML = _asset_path("admin-page.html")
FA_CSS = _asset_path("fa.css")
FA_SOLID_WOFF2 = _asset_path("fa-solid-900.woff2")
ADMIN_MESSAGES_FILE = _asset_path("admin-messages.json")
DEVICES_MESSAGES_FILE = _asset_path("devices-messages.json")
ADMIN_MASTERY = _asset_path("admin-mastery.js")
ADMIN_BOOT = _asset_path("admin-boot.js")
ADMIN_API = _asset_path("admin-api.js")
ADMIN_QUESTION_FORM = _asset_path("admin-question-form.js")
ADMIN_SUBJECT_PANEL = _asset_path("admin-subject-panel.js")
ADMIN_IMPORT_PANEL = _asset_path("admin-import-panel.js")
ADMIN_SHELL = _asset_path("admin-shell.js")
ADMIN_BOOT_ERROR = _asset_path("admin-boot-error.js")
COMMON_CSS = _asset_path("common.css")
COMMON_JS = _asset_path("common.js")
DEVICES_PAGE = _asset_path("devices-page.html")
LOGIN_HTML = _asset_path("login.html")
PASSWORD_HTML = _asset_path("password.html")
PASSWORD_JS = _asset_path("password.js")
AUTH_CSS = _asset_path("auth.css")
AUTH_MODAL_JS = _asset_path("auth-modal.js")
DEVICES_CSS = _asset_path("devices.css")
DEVICES_JS = _asset_path("devices-common.js")
AUDIT_PAGE_HTML = _asset_path("audit-page.html")
AUDIT_CSS = _asset_path("audit.css")
AUDIT_JS = _asset_path("audit.js")
ADB_COMMANDS_FILE = _asset_path("adb-commands.json")
ROM_RULES_FILE = _asset_path("device-rom-rules.json")
_ROM_RULES_CACHE = None
ADB_LOCK = threading.Lock()
ADB_RATE_LOCK = threading.Lock()
ADB_LAST_ACTION = {}
ADB_RATE_MS = 10 * 1000
ADB_AVAILABLE = False

# 普通部署从 shared 目录读取；单文件打包时由构建脚本写入 EMBEDDED_ASSETS。
EMBEDDED_ASSETS = {}


def read_asset(name, path):
    """读取共享资源；单文件版优先使用 EMBEDDED_ASSETS。"""
    data = EMBEDDED_ASSETS.get(name)
    if data is not None:
        return data
    with open(path, "rb") as f:
        return f.read()

ADMIN_MESSAGES = json.loads(
    read_asset("admin-messages.json", ADMIN_MESSAGES_FILE).decode("utf-8"))
try:
    DEVICES_MESSAGES = json.loads(
        read_asset("devices-messages.json", DEVICES_MESSAGES_FILE).decode("utf-8"))
except Exception:
    DEVICES_MESSAGES = {"errors": {}, "logs": {}, "status": {}}


def _server_log(where, exc):
    """异常细节只写服务端日志，绝不回给浏览器（复审 R-26 补充说明）。"""
    try:
        sys.stderr.write("[SERVER_ERROR] %s: %r\n" % (where, exc))
    except Exception:
        pass


def _section_message(messages, section, key, **kwargs):
    text = (messages.get(section) or {}).get(key, key)
    for name, value in kwargs.items():
        if isinstance(value, BaseException):
            # 统一兜底：任何把异常对象塞进 detail 的调用都在这里被脱敏
            _server_log("%s.%s" % (section, key), value)
            value = "详情见服务端日志"
        text = text.replace("{" + name + "}", str(value))
    return text


def localized_error(code: str) -> str:
    """把错误码翻成中文；文案缺失或占位符未填时退回通用文案（P-29）。"""
    text = _section_message(ADMIN_MESSAGES, "errors", code, detail="")
    if not text or "{" in text or text == code:
        text = admin_msg("errors", "GENERIC_ERROR")
    return text


def admin_msg(section: str, key: str, **kwargs) -> str:
    """按分类取题库后台文案。"""
    return _section_message(ADMIN_MESSAGES, section, key, **kwargs)


def devices_msg(section: str, key: str, **kwargs) -> str:
    """按分类取设备后台文案。"""
    group = DEVICES_MESSAGES.get(section) or {}
    text = group.get(key)
    if text is None and section == "status":
        # 状态码只用于后端判断，展示层永远拿中文；缺映射时回退「未知状态」。
        text = group.get("UNKNOWN", key)
    if text is None:
        text = key
    for name, value in kwargs.items():
        if isinstance(value, BaseException):
            _server_log("devices.%s" % key, value)
            value = "详情见服务端日志"
        text = text.replace("{" + name + "}", str(value))
    return text



AUTH = {}
AUTH_LOCK = threading.RLock()
SESSIONS = {}
SESSIONS_LOCK = threading.RLock()
LOGIN_FAILS = {}
LOGIN_LOCK = threading.RLock()


def _now_ms():
    return int(time.time() * 1000)


def _atomic_write_json(path, data):
    # 唯一临时名：并发改密/写掌握度时不会互相覆盖同一个 .tmp（复审 N-39）
    directory = os.path.dirname(path) or "."
    fd, tmp = tempfile.mkstemp(prefix=os.path.basename(path) + ".",
                               suffix=".tmp", dir=directory)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
            f.flush()
            os.fsync(f.fileno())
        try:
            os.chmod(tmp, 0o600)
        except Exception:
            pass
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            try:
                os.remove(tmp)
            except Exception:
                pass


def _hash_admin_password(password, salt_hex):
    salt = bytes.fromhex(salt_hex)
    return hashlib.pbkdf2_hmac(
        "sha256", str(password).encode("utf-8"), salt, 200_000).hex()


def _write_admin_auth(password, must_change, auth_version=1):
    global AUTH
    salt_hex = secrets.token_hex(16)
    data = {
        "version": 1,
        "salt": salt_hex,
        "password_hash": _hash_admin_password(password, salt_hex),
        "must_change": bool(must_change),
        "auth_version": max(1, int(auth_version or 1)),
    }
    _atomic_write_json(ADMIN_AUTH_FILE, data)
    _atomic_write_json(ADMIN_STATE_FILE, {"initialized": True})
    with AUTH_LOCK:
        AUTH = dict(data)
    return data


def _read_auth_version():
    try:
        with open(ADMIN_AUTH_FILE, encoding="utf-8") as f:
            return int(json.load(f).get("auth_version") or 1)
    except Exception:
        return 1


def _load_admin_auth():
    with open(ADMIN_AUTH_FILE, encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict):
        raise ValueError("admin auth file invalid")
    if not data.get("salt") or not data.get("password_hash"):
        raise ValueError("admin auth file incomplete")
    data["must_change"] = bool(data.get("must_change"))
    data["auth_version"] = max(1, int(data.get("auth_version") or 1))
    return data


def _init_admin_auth():
    global AUTH
    reset = os.path.exists(RESET_PASSWORD_MARKER)
    if reset:
        _write_admin_auth(DEFAULT_ADMIN_PASSWORD, True, _read_auth_version() + 1)
        try:
            os.remove(RESET_PASSWORD_MARKER)
        except Exception as e:
            raise RuntimeError("reset admin password failed: %s" % e)
        print("管理员密码已重置为默认密码，请登录后立即修改。", flush=True)
        return

    if not os.path.exists(ADMIN_AUTH_FILE):
        if os.path.exists(ADMIN_STATE_FILE):
            raise RuntimeError(
                "admin_auth.json 缺失，但系统已初始化；"
                "请放置 RESET_ADMIN_PASSWORD 后重启。")
        _write_admin_auth(DEFAULT_ADMIN_PASSWORD, True, 1)
        print("首次启动：管理员密码为 admin（只读），请登录后修改。", flush=True)
        return

    try:
        data = _load_admin_auth()
    except Exception as e:
        raise RuntimeError("管理员凭据文件损坏：%s；请放置 RESET_ADMIN_PASSWORD 后重启。" % e)
    with AUTH_LOCK:
        AUTH = data
    if not os.path.exists(ADMIN_STATE_FILE):
        _atomic_write_json(ADMIN_STATE_FILE, {"initialized": True})


def _verify_admin_password(password):
    with AUTH_LOCK:
        data = dict(AUTH)
    if not data:
        return False
    expected = str(data.get("password_hash") or "")
    actual = _hash_admin_password(password, str(data.get("salt") or ""))
    return hmac.compare_digest(expected, actual)


def _must_change_password():
    with AUTH_LOCK:
        return bool(AUTH.get("must_change"))


def _clear_all_sessions():
    with SESSIONS_LOCK:
        SESSIONS.clear()


def _create_session():
    token = secrets.token_urlsafe(32)
    with AUTH_LOCK:
        version = int(AUTH.get("auth_version") or 1)
    with SESSIONS_LOCK:
        SESSIONS[token] = {"expires": _now_ms() + SESSION_TTL_MS, "version": version}
    return token


def _audit_path(day=None):
    day = day or datetime.datetime.now().strftime("%Y%m%d")
    return os.path.join(AUDIT_DIR, "audit-%s.jsonl" % day)


def _audit_cleanup_unlocked():
    global _AUDIT_LAST_CLEAN_DAY
    today = datetime.datetime.now().strftime("%Y%m%d")
    if _AUDIT_LAST_CLEAN_DAY == today:
        return
    _AUDIT_LAST_CLEAN_DAY = today
    try:
        files = []
        for name in os.listdir(AUDIT_DIR):
            if not name.startswith("audit-") or not name.endswith(".jsonl"):
                continue
            path = os.path.join(AUDIT_DIR, name)
            try:
                files.append((os.path.getmtime(path), os.path.getsize(path), path))
            except OSError:
                pass
        files.sort()
        cutoff = time.time() - AUDIT_KEEP_DAYS * 86400
        total = sum(size for _, size, _ in files)
        for mtime, size, path in files:
            if mtime < cutoff or total > AUDIT_MAX_BYTES:
                try:
                    os.remove(path)
                    total -= size
                except OSError:
                    pass
    except OSError:
        pass


def _audit_write(event, **fields):
    record = {
        "ts": datetime.datetime.now().isoformat(timespec="seconds"),
        "ts_ms": int(time.time() * 1000),
        "event": event,
    }
    record.update(fields)
    line = json.dumps(record, ensure_ascii=False, separators=(",", ":")) + "\n"
    try:
        with AUDIT_LOCK:
            os.makedirs(AUDIT_DIR, exist_ok=True)
            try:
                os.chmod(AUDIT_DIR, 0o700)
            except OSError:
                pass
            path = _audit_path()
            with open(path, "a", encoding="utf-8") as f:
                f.write(line)
                f.flush()
                # 审计是高频低价值数据；默认只 flush，避免每条记录 fsync 串行拖慢登录/管理 POST。
                # 需要强持久化时设 KIDSLOCK_AUDIT_FSYNC=1。
                if AUDIT_FSYNC:
                    os.fsync(f.fileno())
            try:
                os.chmod(path, 0o600)
            except OSError:
                pass
            _audit_cleanup_unlocked()
        return True
    except Exception as e:
        sys.stderr.write("[AUDIT_FAILED] %r\n" % (e,))
        return False


def _audit_session_hash(token):
    if not token:
        return ""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()[:8]


def _audit_read(event="", limit=200):
    try:
        limit = max(1, min(int(limit), 1000))
    except Exception:
        limit = 200
    items = []
    try:
        names = sorted([n for n in os.listdir(AUDIT_DIR)
                        if n.startswith("audit-") and n.endswith(".jsonl")], reverse=True)
    except OSError:
        return items
    for name in names:
        path = os.path.join(AUDIT_DIR, name)
        try:
            with open(path, "r", encoding="utf-8") as f:
                lines = f.readlines()
        except OSError:
            continue
        for line in reversed(lines):
            line = line.strip()
            if not line:
                continue
            try:
                rec = json.loads(line)
            except Exception:
                continue
            if event and rec.get("event") != event:
                continue
            items.append(rec)
            if len(items) >= limit:
                return items
    return items


def _session_valid(token):
    if not token:
        return False
    with AUTH_LOCK:
        version = int(AUTH.get("auth_version") or 1)
    with SESSIONS_LOCK:
        item = SESSIONS.get(token)
        if not item:
            return False
        if item.get("expires", 0) <= _now_ms() or item.get("version") != version:
            SESSIONS.pop(token, None)
            return False
    return True


def _drop_session(token):
    if not token:
        return
    with SESSIONS_LOCK:
        SESSIONS.pop(token, None)


def _login_locked(ip):
    """返回还需等待的毫秒数；0 表示可以尝试登录。"""
    with LOGIN_LOCK:
        return _login_locked_unlocked(ip)


def _login_locked_unlocked(ip):
    """调用方必须已持有 LOGIN_LOCK。"""
    now = _now_ms()
    remain = 0
    for key in (ip, LOGIN_GLOBAL_KEY):
        item = LOGIN_FAILS.get(key)
        if not item:
            continue
        locked_until = int(item.get("locked_until") or 0)
        if locked_until > now:
            remain = max(remain, locked_until - now)
        elif now - int(item.get("first") or 0) > LOGIN_WINDOW_MS:
            LOGIN_FAILS.pop(key, None)
    return remain


def _bump_login_entry(key, now, threshold):
    """累计一次失败；达到阈值时按指数退避上锁。"""
    item = LOGIN_FAILS.get(key)
    if not item or now - int(item.get("first") or 0) > LOGIN_WINDOW_MS:
        item = {"count": 0, "first": now, "lock_level": 0, "locked_until": 0}
    item["count"] = int(item.get("count") or 0) + 1
    if item["count"] >= threshold:
        level = min(int(item.get("lock_level") or 0) + 1, 10)
        item["lock_level"] = level
        item["locked_until"] = now + min(LOGIN_BASE_LOCK_MS * (2 ** (level - 1)), LOGIN_MAX_LOCK_MS)
        item["count"] = 0
        item["first"] = now
    LOGIN_FAILS[key] = item


def _save_login_fails_locked():
    """把登录失败计数落盘；调用方必须持有 LOGIN_LOCK。"""
    try:
        _atomic_write_json(LOGIN_FILE, {"fails": LOGIN_FAILS, "saved_at": _now_ms()})
    except Exception:
        pass


def _record_login_failure(ip):
    with LOGIN_LOCK:
        _record_login_failure_unlocked(ip)


def _record_login_failure_unlocked(ip):
    """调用方必须已持有 LOGIN_LOCK。"""
    now = _now_ms()
    _bump_login_entry(ip, now, LOGIN_MAX_FAILS)
    _bump_login_entry(LOGIN_GLOBAL_KEY, now, LOGIN_GLOBAL_MAX_FAILS)
    _save_login_fails_locked()


def _reset_login_failures(ip):
    with LOGIN_LOCK:
        _reset_login_failures_unlocked(ip)


def _reset_login_failures_unlocked(ip):
    """调用方必须已持有 LOGIN_LOCK。"""
    LOGIN_FAILS.pop(ip, None)
    LOGIN_FAILS.pop(LOGIN_GLOBAL_KEY, None)
    _save_login_fails_locked()


def _load_login_fails():
    """启动时加载持久化的失败计数，并清理已过期条目。"""
    global LOGIN_FAILS
    try:
        with open(LOGIN_FILE, encoding="utf-8") as f:
            raw = json.load(f)
    except Exception:
        return
    items = raw.get("fails") if isinstance(raw, dict) else None
    if not isinstance(items, dict):
        return
    now = _now_ms()
    loaded = {}
    for key, item in items.items():
        if not isinstance(item, dict):
            continue
        locked_until = int(item.get("locked_until") or 0)
        first = int(item.get("first") or 0)
        if locked_until > now or now - first <= LOGIN_WINDOW_MS:
            loaded[str(key)] = {
                "count": int(item.get("count") or 0),
                "first": first,
                "lock_level": int(item.get("lock_level") or 0),
                "locked_until": locked_until,
            }
    with LOGIN_LOCK:
        LOGIN_FAILS = loaded


_load_login_fails()


class DeviceError(ValueError):
    """设备后台业务异常；文本来自 devices-messages.json。"""

    def __init__(self, code: str, **params):
        super().__init__(devices_msg("errors", code, **params))
        self.code = code


class AdminError(ValueError):
    """带错误码和字段的题库后台业务异常。"""
    def __init__(self, code: str, field: str = "", **params):
        super().__init__(admin_msg("errors", code, **params))
        self.code = code
        self.field = field
        self.params = params


ASSET_FILES = {
    "/admin.css": ("admin.css", ADMIN_CSS, "text/css; charset=utf-8"),
    "/fa.css": ("fa.css", FA_CSS, "text/css; charset=utf-8"),
    "/fa-solid-900.woff2": ("fa-solid-900.woff2", FA_SOLID_WOFF2, "font/woff2"),
    "/admin-common.js": ("admin-common.js", ADMIN_COMMON, "application/javascript; charset=utf-8"),
    "/admin-core.js": ("admin-core.js", ADMIN_CORE, "application/javascript; charset=utf-8"),
    "/admin-page.js": ("admin-page.js", ADMIN_PAGE, "application/javascript; charset=utf-8"),
    "/admin-mastery.js": ("admin-mastery.js", ADMIN_MASTERY, "application/javascript; charset=utf-8"),
    "/admin-boot.js": ("admin-boot.js", ADMIN_BOOT, "application/javascript; charset=utf-8"),
    "/admin-api.js": ("admin-api.js", ADMIN_API, "application/javascript; charset=utf-8"),
    "/admin-question-form.js": ("admin-question-form.js", ADMIN_QUESTION_FORM, "application/javascript; charset=utf-8"),
    "/admin-subject-panel.js": ("admin-subject-panel.js", ADMIN_SUBJECT_PANEL, "application/javascript; charset=utf-8"),
    "/admin-import-panel.js": ("admin-import-panel.js", ADMIN_IMPORT_PANEL, "application/javascript; charset=utf-8"),
    "/admin-shell.js": ("admin-shell.js", ADMIN_SHELL, "application/javascript; charset=utf-8"),
    "/auth.css": ("auth.css", AUTH_CSS, "text/css; charset=utf-8"),
    "/auth-modal.js": ("auth-modal.js", AUTH_MODAL_JS, "application/javascript; charset=utf-8"),
    "/admin-boot-error.js": ("admin-boot-error.js", ADMIN_BOOT_ERROR, "application/javascript; charset=utf-8"),
    "/password.js": ("password.js", PASSWORD_JS, "application/javascript; charset=utf-8"),
    "/common.css": ("common.css", COMMON_CSS, "text/css; charset=utf-8"),
    "/common.js": ("common.js", COMMON_JS, "application/javascript; charset=utf-8"),
    "/devices-page.html": ("devices-page.html", DEVICES_PAGE, "text/html; charset=utf-8"),
    "/devices.css": ("devices.css", DEVICES_CSS, "text/css; charset=utf-8"),
    "/devices-common.js": ("devices-common.js", DEVICES_JS, "application/javascript; charset=utf-8"),
    "/audit.css": ("audit.css", AUDIT_CSS, "text/css; charset=utf-8"),
    "/audit.js": ("audit.js", AUDIT_JS, "application/javascript; charset=utf-8"),
}

# 题库文件和内存数据共用一把锁，所有写操作必须先拿锁。
BANK_LOCK = threading.Lock()

DEFAULT_SUBJECT_PREFIX = {
    "语文": "chinese", "数学": "math", "英语": "english", "荷兰语": "dutch",
    "物理": "physics", "化学": "chemistry", "生物": "biology", "历史": "history",
    "地理": "geography", "道德与法治": "moral", "科学": "science", "政治": "politics",
}


# ==================== 学科前缀与题库结构 ====================
def _normalize_subject_prefix(name, used):
    """为学科生成唯一前缀；优先使用内置映射。"""
    p = DEFAULT_SUBJECT_PREFIX.get(name)
    if not p:
        p = re.sub(r'[^a-z0-9]', '', name.lower()) or 'subj'
    if not p[0].isalpha():
        p = 'subj' + p
    base = p
    i = 2
    while p in used:
        p = base + str(i); i += 1
    used.add(p)
    return p


def _ensure_subjects(data: dict) -> dict:
    """保证题库包含 subjects 数组，并根据题目补齐缺失学科。"""
    subjects = data.get("subjects")
    if isinstance(subjects, list) and subjects:
        used = {s.get("prefix") for s in subjects if s.get("prefix")}
        for s in subjects:
            if not s.get("prefix"):
                s["prefix"] = _normalize_subject_prefix(s.get("name", ""), used)
        return data
    names = []
    for q in data.get("questions", []):
        n = q.get("subject", "")
        if n and n not in names: names.append(n)
    used = set(); subjects = []
    for n in names:
        p = _normalize_subject_prefix(n, used)
        subjects.append({"name": n, "prefix": p})
    data["subjects"] = subjects
    return data


def load_bank():
    """加载 questions.json；文件不存在时创建空题库。"""
    if not os.path.exists(BANK):
        empty = {"questions": [], "subjects": [], "meta": {}}
        fd, tmp_path = tempfile.mkstemp(prefix="questions.", suffix=".tmp", dir=DIR)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                json.dump(empty, f, ensure_ascii=False, indent=2)
                f.flush()
                os.fsync(f.fileno())
            os.replace(tmp_path, BANK)
        finally:
            if os.path.exists(tmp_path):
                try:
                    os.remove(tmp_path)
                except Exception:
                    pass
        print(admin_msg("logs", "BANK_CREATED", path=BANK), flush=True)
    with open(BANK, encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict) or not isinstance(data.get("questions"), list):
        raise ValueError(admin_msg("errors", "BANK_FORMAT_INVALID"))
    return _ensure_subjects(data)

BANK_DATA = load_bank()
QUESTIONS = BANK_DATA["questions"]

MASTERY_FILE = os.path.join(DIR, "mastery.json")


def _load_mastery():
    """加载掌握度；文件损坏时不要拦住服务启动（复审 N-18）。"""
    if not os.path.exists(MASTERY_FILE):
        return {}
    try:
        with open(MASTERY_FILE, encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except Exception as e:
        try:
            broken = MASTERY_FILE + ".corrupt-%d" % int(time.time())
            shutil.copyfile(MASTERY_FILE, broken)
            print("mastery.json corrupted, kept copy at %s: %s" % (broken, e),
                  file=sys.stderr, flush=True)
        except Exception:
            pass
        return {}


mastery = _load_mastery()
MASTERY_LOCK = threading.Lock()

SELECTION_FILE = os.path.join(DIR, "selection.json")


def _load_selection():
    if not os.path.exists(SELECTION_FILE):
        return {}
    try:
        with open(SELECTION_FILE, encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


selection = _load_selection()
SELECTION_LOCK = threading.Lock()

# ==================== 设备心跳、取题记录与探测 ====================
DEVICES_FILE = os.path.join(DIR, "devices.json")
DEVICES_LOCK = threading.Lock()
HEARTBEAT_INTERVAL_MS = 60 * 1000
HEARTBEAT_MISSED_LIMIT = 3
HEARTBEAT_GRACE_MS = 30 * 1000
HEARTBEAT_TIMEOUT_MS = (HEARTBEAT_INTERVAL_MS * HEARTBEAT_MISSED_LIMIT
                        + HEARTBEAT_GRACE_MS)

# 远程升级：APK 上限、保存目录、任务超时、保留文件数
MAX_BODY_APK = 20 * 1024 * 1024
UPDATES_DIR = os.path.join(DIR, "updates")
UPDATE_TIMEOUT_MS = 10 * 60 * 1000
UPDATE_KEEP_FILES = 5
UPDATES_INDEX = os.path.join(UPDATES_DIR, "index.json")
# 同时在处理的连接上限：空闲连接过多会先耗尽线程与 fd（复审 N-42）
MAX_ACTIVE_CONNECTIONS = 32
ACTIVE_CONNECTIONS = 0
ACTIVE_LOCK = threading.Lock()
FETCH_TIMEOUT_MS = 30 * 60 * 1000
PROBE_INTERVAL_SEC = 10 * 60
PROBE_WAKE = threading.Event()


def _run_system_ping(ip):
    binary = shutil.which("ping")
    if not binary:
        return False
    cmd = ([binary, "-n", "1", "-w", "1000", ip] if os.name == "nt"
           else [binary, "-c", "1", "-W", "1", ip])
    try:
        return subprocess.run(cmd, stdout=subprocess.DEVNULL,
                              stderr=subprocess.DEVNULL, timeout=3).returncode == 0
    except Exception:
        return False


def _run_ping3(ip):
    if not HAS_PING3:
        return False
    try:
        result = ping3.ping(ip, timeout=1)
        # ping3 失败可能返回 None（超时）或 False（错误）；只有数字延迟才是成功。
        return isinstance(result, (int, float)) and not isinstance(result, bool)
    except Exception:
        return False


def _detect_ping_backend():
    """检测 ping 能力；真正的 NET_RAW 判断靠回环实测。"""
    logs = []
    system_bin = shutil.which("ping")
    system_ok = bool(system_bin and _run_system_ping("127.0.0.1"))
    if not system_bin:
        logs.append("IPUTILS_MISSING")
    elif system_ok:
        logs.append("IPUTILS_INSTALLED")
    else:
        logs.append("IPUTILS_INSTALLED_NO_NET_RAW")

    ping3_ok = bool(HAS_PING3 and _run_ping3("127.0.0.1"))
    if not HAS_PING3:
        logs.append("PING3_MISSING")
    elif ping3_ok:
        logs.append("PING3_INSTALLED")
    else:
        logs.append("PING3_INSTALLED_NO_NET_RAW")

    if system_ok:
        backend = "system"
        logs.append("PING_BACKEND_IPUTILS")
    elif ping3_ok:
        backend = "ping3"
        logs.append("PING_BACKEND_PING3")
    else:
        backend = ""
        logs.append("PING_DISABLED")
        logs.append("PING_INSTALL_HINT")
    return bool(backend), backend, logs


PING_AVAILABLE, PING_BACKEND, PING_LOG_KEYS = _detect_ping_backend()


def _load_devices():
    """读取设备记录；文件损坏时从空列表继续。"""
    if not os.path.exists(DEVICES_FILE):
        return {}
    try:
        with open(DEVICES_FILE, encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except Exception as e:
        # 损坏时保留原文件，避免下一次心跳把它彻底覆盖掉（复审 N-18）
        try:
            broken = DEVICES_FILE + ".corrupt-%d" % int(time.time())
            shutil.copyfile(DEVICES_FILE, broken)
            print("devices.json corrupted, kept copy at %s: %s" % (broken, e),
                  file=sys.stderr, flush=True)
        except Exception:
            pass
        return {}


DEVICES = _load_devices()


DEVICES_DIRTY = False
DEVICES_FLUSH_INTERVAL = 5.0


def _save_devices_unlocked():
    """标记设备文件需要落盘；由后台线程合并写入（复审 N-41）。"""
    global DEVICES_DIRTY
    DEVICES_DIRTY = True


def _write_devices_locked():
    """真正落盘；调用方持有 DEVICES_LOCK 并已确认 DIRTY。"""
    global DEVICES_DIRTY
    fd, tmp_path = tempfile.mkstemp(prefix="devices.", suffix=".tmp", dir=DIR)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(DEVICES, f, ensure_ascii=False, indent=1)
            f.flush(); os.fsync(f.fileno())
        os.replace(tmp_path, DEVICES_FILE)
        DEVICES_DIRTY = False
    finally:
        if os.path.exists(tmp_path):
            try: os.remove(tmp_path)
            except OSError: pass


def flush_devices(force=False):
    """把待写内容落盘；force=True 时即使没脏也写（用于退出前）。"""
    global DEVICES_DIRTY
    with DEVICES_LOCK:
        if not DEVICES_DIRTY and not force:
            return
        if not os.path.isdir(DIR):
            # 运行目录已被删除（测试清理/卸载）：直接丢弃，不再报错
            DEVICES_DIRTY = False
            return
        try:
            _write_devices_locked()
        except FileNotFoundError:
            DEVICES_DIRTY = False
        except Exception as e:
            print("flush devices failed: %s" % e, file=sys.stderr, flush=True)


def _devices_flusher():
    while True:
        time.sleep(DEVICES_FLUSH_INTERVAL)
        try:
            flush_devices()
        except Exception:
            pass


threading.Thread(target=_devices_flusher, daemon=True, name="devices-flusher").start()
import atexit as _atexit
_atexit.register(lambda: flush_devices(force=True))


def _as_bool(value):
    return value is True or str(value).strip().lower() in ("1", "true", "yes", "on")


def _text(value, limit=128):
    return str(value or "").strip()[:limit]


def _now_ms():
    return int(time.time() * 1000)


def _norm_ip(value):
    raw = str(value or "").strip()
    try:
        ip = ipaddress.ip_address(raw)
        if ip.version == 6 and ip.ipv4_mapped:
            return str(ip.ipv4_mapped)
        return str(ip)
    except Exception:
        return raw


def _find_device_key(child_id="", ip="", device_id="", old_fetch_only=False):
    """自动合并：device_id 精确；或 child_id 和 IP 同时相同。"""
    if device_id and device_id in DEVICES:
        return device_id
    child_id = _text(child_id, 128)
    ip = _norm_ip(ip)
    if not child_id or not ip:
        return ""
    candidates = []
    for key, rec in DEVICES.items():
        if _text(rec.get("child_id"), 128) != child_id:
            continue
        if _norm_ip(rec.get("ip")) != ip:
            continue
        if old_fetch_only and rec.get("has_heartbeat"):
            continue
        candidates.append(key)
    return candidates[0] if len(candidates) == 1 else ""


def _device_key_for_fetch(child_id, ip):
    found = _find_device_key(child_id=child_id, ip=ip)
    if found:
        return found
    child_id = _text(child_id, 128)
    ip = _norm_ip(ip)
    if child_id:
        return "child:" + child_id + ("@" + ip if ip else "")
    return "ip:" + ip


def record_heartbeat(payload, client_ip):
    """保存心跳；自动合并需要旧记录无心跳且 child_id 和 IP 同时相同。"""
    if not isinstance(payload, dict):
        raise DeviceError("PAYLOAD_INVALID")
    device_id = _text(payload.get("device_id"), 128)
    if not device_id or not re.fullmatch(r"[A-Za-z0-9_.:-]+", device_id):
        raise DeviceError("DEVICE_ID_REQUIRED")
    child_id = _text(payload.get("child_id"), 128)
    client_ip = _norm_ip(client_ip)
    try:
        web_port = int(payload.get("web_port", 0) or 0)
    except (TypeError, ValueError):
        web_port = 0
    if web_port < 1024 or web_port > 65535:
        web_port = 0
    now = _now_ms()
    android_id = _text(payload.get("android_id"), 128)
    with DEVICES_LOCK:
        # device_id 变了（重装/重置）但 android_id 没变：继承旧记录的名字与端口（复审 N-43）
        if device_id not in DEVICES and android_id:
            for old_k, old_v in list(DEVICES.items()):
                if old_k == device_id:
                    continue
                if _text(old_v.get("android_id"), 128) != android_id:
                    continue
                migrated = dict(old_v)
                migrated["key"] = device_id
                migrated["device_id"] = device_id
                DEVICES[device_id] = migrated
                DEVICES.pop(old_k, None)
                _save_devices_unlocked()
                break
        old_key = _find_device_key(child_id=child_id, ip=client_ip,
                                   device_id=device_id, old_fetch_only=True)
        old = dict(DEVICES.get(old_key) or {})
        if old_key and old_key != device_id:
            DEVICES.pop(old_key, None)
        permissions_reported = any(k in payload for k in (
            "accessibility_enabled", "notification_access_enabled",
            "overlay_allowed", "notifications_allowed", "full_screen_intent_allowed"))
        old_ip = _norm_ip(old.get("ip"))
        old_port = int(old.get("web_port") or 0)
        old_web = _as_bool(old.get("web_enabled"))
        old_listening = _as_bool(old.get("web_listening"))
        new_ip = client_ip or old_ip
        new_web = _as_bool(payload.get("web_enabled"))
        new_listening = _as_bool(payload.get("web_listening"))
        old_last_seen = int(old.get("last_seen") or 0)
        coming_back = (bool(old.get("has_heartbeat")) and old_last_seen > 0
                       and now - old_last_seen > HEARTBEAT_TIMEOUT_MS)
        probe_changed = (not old or old_ip != new_ip or old_port != web_port
                         or old_web != new_web or old_listening != new_listening
                         or coming_back)
        record = old
        refresh_token = _text(payload.get("web_refresh_token"), 128)
        if refresh_token:
            record["web_refresh_token"] = refresh_token
        if probe_changed:
            record["probe_epoch"] = int(old.get("probe_epoch") or 0) + 1
            record["last_web_ok"] = None
            record["last_web_probe"] = 0
            if old_ip != new_ip:
                record["last_ping_ok"] = None
            record["probe_pending"] = True
        else:
            record.setdefault("probe_epoch", 1)
            record.setdefault("probe_pending", False)
        record.update({
            "key": device_id,
            "device_id": device_id,
            "child_id": child_id,
            "source": "heartbeat",
            "has_heartbeat": True,
            "android_id": android_id,
            "model": _text(payload.get("model"), 80),
        "manufacturer": _text(payload.get("manufacturer"), 80),
            "app_version": _text(payload.get("app_version"), 40),
        "version_code": _safe_int(payload.get("version_code")),
            "ip": client_ip or _text(old.get("ip"), 64),
            "web_port": web_port,
            "web_enabled": _as_bool(payload.get("web_enabled")),
            "web_listening": _as_bool(payload.get("web_listening")),
            "accessibility_enabled": _as_bool(payload.get("accessibility_enabled")),
            "notification_access_enabled": _as_bool(payload.get("notification_access_enabled")),
            "overlay_allowed": _as_bool(payload.get("overlay_allowed")),
            "notifications_allowed": _as_bool(payload.get("notifications_allowed")),
            # 全屏通知权限：老客户端没有该字段时保持 None（未知）
            "full_screen_intent_allowed": _optional_bool(payload, "full_screen_intent_allowed"),
            "battery_state": _battery_state(payload),
            "service_state": _service_state(payload),
            "service_heartbeat_at": _safe_int(payload.get("service_heartbeat_at")),
            "android_version": _text(payload.get("android_version"), 40),
            "android_sdk": _safe_int(payload.get("android_sdk")),
            "adb_state": _adb_state(payload),
            "adb_port_5555": _adb_port(payload),
            "permissions_reported": permissions_reported,
            "child_mode": _optional_bool(payload, "child_mode"),
            "mode": _text(payload.get("mode"), 16),
            "schedule_mode": _optional_bool(payload, "schedule_mode"),
            "effective_mode": _text(payload.get("effective_mode"), 16),
            "device_owner": _optional_bool(payload, "device_owner"),
        "update_supported": _optional_bool(payload, "update_supported"),
            "profile_owner": _optional_bool(payload, "profile_owner"),
            "uninstall_blocked": _optional_bool(payload, "uninstall_blocked"),
            "home_mode": _optional_bool(payload, "home_mode"),
            "mode_reported": ("home_mode" in payload and "child_mode" in payload),
            "first_seen": int(old.get("first_seen") or now),
            "last_seen": now,
        "foreground": _clean_foreground(payload),
        "playing": _clean_playing(payload),
        "status": _clean_status(payload),
        "today_stats": _clean_today(payload),
        })
        last_up = payload.get("last_upgrade")
        if isinstance(last_up, dict) and _safe_int(last_up.get("at")) > 0:
            record["last_upgrade_client"] = {
                "version": _text(last_up.get("version"), 40),
                "at": _safe_int(last_up.get("at")),
                "source": _text(last_up.get("source"), 20) or "external",
                "last_update_time": _safe_int(last_up.get("last_update_time")),
            }
        if "last_fetch" not in record:
            record["last_fetch"] = 0
        if "manual_port" not in record:
            record["manual_port"] = 0
        DEVICES[device_id] = record
        _apply_update_result(record, payload.get("update_result"))
        _detect_external_upgrade(record, _safe_int(old.get("version_code")), payload, now)
        _save_devices_unlocked()
        if probe_changed:
            PROBE_WAKE.set()
        return record


def _last_upgrade_view(rec):
    client = rec.get("last_upgrade_client")
    if isinstance(client, dict) and client.get("at"):
        return {
            "version": client.get("version") or "",
            "at": int(client.get("at") or 0),
            "source": client.get("source") or "external",
        }
    task = rec.get("update")
    if isinstance(task, dict) and task.get("status") == "success":
        return {
            "version": task.get("version") or "",
            "at": int(task.get("finished_at") or 0),
            "source": task.get("source") or "remote",
        }
    ext = rec.get("last_external_upgrade")
    if isinstance(ext, dict) and ext.get("at"):
        return {
            "version": ext.get("version") or "",
            "at": int(ext.get("at") or 0),
            "source": "external",
        }
    return None


def _detect_external_upgrade(record, old_code, payload, now):
    new_code = _safe_int(payload.get("version_code"))
    if old_code <= 0 or new_code <= 0 or old_code == new_code:
        return
    task = record.get("update")
    if isinstance(task, dict) and task.get("status") == "success":
        reported = str(task.get("version") or "")
        current = str(payload.get("app_version") or "")
        if reported and current and reported == current:
            return
    record["last_external_upgrade"] = {
        "version": _text(payload.get("app_version"), 40),
        "version_code": new_code,
        "at": now,
        "source": "external",
    }


def _snapshot_text(obj, key, limit=120):
    if not isinstance(obj, dict):
        return ""
    return _text(obj.get(key), limit)


def _snapshot_int(obj, key):
    if not isinstance(obj, dict):
        return 0
    return _safe_int(obj.get(key))


def _clean_foreground(payload):
    obj = payload.get("foreground")
    if not isinstance(obj, dict):
        return {}
    return {"package": _snapshot_text(obj, "package", 120),
            "label": _snapshot_text(obj, "label", 120)}


def _clean_playing(payload):
    obj = payload.get("playing")
    if not isinstance(obj, dict):
        return {}
    return {"active": bool(obj.get("active")),
            "title": _snapshot_text(obj, "title", 120),
            "artist": _snapshot_text(obj, "artist", 120),
            "package": _snapshot_text(obj, "package", 120),
            # 界面标题回退标记：卡片据此显示来源，不能丢
            "uiFallback": bool(obj.get("uiFallback"))}


def _clean_status(payload):
    obj = payload.get("status")
    if not isinstance(obj, dict):
        return {}
    return {"code": _snapshot_text(obj, "code", 40),
            "remaining_seconds": _snapshot_int(obj, "remaining_seconds")}


def _clean_today(payload):
    obj = payload.get("today")
    if not isinstance(obj, dict):
        return {}
    rounds = obj.get("rounds") if isinstance(obj.get("rounds"), dict) else {}
    badge = obj.get("badge") if isinstance(obj.get("badge"), dict) else {}
    return {
        "answered": _snapshot_int(obj, "answered"),
        "correct": _snapshot_int(obj, "correct"),
        "wrong": _snapshot_int(obj, "wrong"),
        "rounds": {
            "lock": _snapshot_int(rounds, "lock"),
            "practice": _snapshot_int(rounds, "practice"),
            "limit": _snapshot_int(rounds, "limit"),
            "challenge": _snapshot_int(rounds, "challenge"),
        },
        "remaining_seconds": _snapshot_int(obj, "remaining_seconds"),
        "limit_enabled": bool(obj.get("limit_enabled")),
        "total_seconds": _snapshot_int(obj, "total_seconds"),
        "reward_seconds": _snapshot_int(obj, "reward_seconds"),
        "badge": {
            "period": _snapshot_text(badge, "period", 20),
            "rewarded": _snapshot_int(badge, "rewarded"),
            "success": _snapshot_int(badge, "success"),
            "visible": bool(badge.get("visible")),
        },
    }


def _update_view(task):
    if not isinstance(task, dict):
        return None
    return {
        "task_id": task.get("id") or "",
        "status": task.get("status") or "",
        "reason": task.get("reason") or "",
        "name": task.get("name") or "",
        "original_name": task.get("original_name") or task.get("name") or "",
        "downloaded_at": int(task.get("downloaded_at") or 0),
        "source": task.get("source") or "remote",
        "size": int(task.get("size") or 0),
        "sha256": task.get("sha256") or "",
        "force": bool(task.get("force")),
        "version": task.get("version") or "",
        "created_at": int(task.get("created_at") or 0),
        "finished_at": int(task.get("finished_at") or 0),
    }


def _expire_update(task):
    if not isinstance(task, dict):
        return False
    if task.get("status") in ("pending", "offered", "downloading", "installing"):
        created = int(task.get("created_at") or 0)
        if created and _now_ms() - created > UPDATE_TIMEOUT_MS:
            task["status"] = "failed"
            task["reason"] = "TIMEOUT"
            task["finished_at"] = _now_ms()
            return True
    return False


def _take_pending_update(record):
    task = record.get("update")
    if not isinstance(task, dict):
        return None
    _expire_update(task)
    if task.get("status") not in ("pending", "offered"):
        return None
    task["status"] = "offered"
    task["offered_at"] = _now_ms()
    task["attempts"] = int(task.get("attempts") or 0) + 1
    return {
        "task_id": task.get("id") or "",
        "url": "/updates/%s.apk" % (task.get("sha256") or ""),
        "sha256": task.get("sha256") or "",
        "size": int(task.get("size") or 0),
        "force": bool(task.get("force")),
    }


def _apply_update_result(record, result):
    if not isinstance(result, dict):
        return
    task = record.get("update")
    if not isinstance(task, dict):
        return
    if str(result.get("task_id") or "") != str(task.get("id") or ""):
        return
    status = str(result.get("status") or "").lower()
    if status not in ("success", "failed"):
        return
    task["status"] = status
    task["reason"] = _text(result.get("reason"), 200)
    task["version"] = _text(result.get("version"), 40)
    finished = _safe_int(result.get("finished_at"))
    task["finished_at"] = finished if finished > 0 else _now_ms()
    task["source"] = _text(result.get("source"), 20) or "remote"
    _audit_write("update_result",
                 device={"key": record.get("key") or record.get("device_id") or "",
                         "model": record.get("model") or "",
                         "ip": record.get("ip") or ""},
                 task_id=task.get("id") or "",
                 status=status, reason=task.get("reason") or "",
                 version=task.get("version") or "")


def _load_updates_index():
    try:
        with open(UPDATES_INDEX, "r", encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, list) else []
    except Exception:
        return []


def _save_updates_index(items):
    try:
        os.makedirs(UPDATES_DIR, exist_ok=True)
        tmp = UPDATES_INDEX + ".part"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(items[:50], f, ensure_ascii=False, indent=2)
        os.replace(tmp, UPDATES_INDEX)
    except OSError:
        pass


def _remember_update(sha, name, size):
    items = [it for it in _load_updates_index() if it.get("sha256") != sha]
    items.insert(0, {"sha256": sha, "original_name": name, "size": size,
                     "uploaded_at": _now_ms()})
    _save_updates_index(items)


def _update_file_exists(sha) -> bool:
    sha = str(sha or "").strip()
    return bool(sha) and os.path.isfile(os.path.join(UPDATES_DIR, sha + ".apk"))


def list_updates():
    """上传过的 APK；没有元数据的老文件用 sha256.apk 兜底。

    索引里的条目可能已被 _cleanup_updates 删掉文件（历史上没同步清理索引），
    这里以「文件是否真的存在」为准，避免列表比实际文件多。
    """
    out = []
    known = set()
    for it in _load_updates_index():
        sha = str(it.get("sha256") or "")
        if not _update_file_exists(sha):
            continue
        out.append(it)
        known.add(sha)
    try:
        for n in os.listdir(UPDATES_DIR):
            if not n.endswith(".apk") or n[:-4] in known:
                continue
            path = os.path.join(UPDATES_DIR, n)
            out.append({"sha256": n[:-4], "original_name": n,
                        "size": os.path.getsize(path),
                        "uploaded_at": int(os.path.getmtime(path) * 1000)})
    except OSError:
        pass
    return out


def _note_download(sha, client_ip):
    """设备下载完成（服务端已发送）后，把对应任务标为 downloaded。"""
    now = _now_ms()
    changed = False
    with DEVICES_LOCK:
        for rec in DEVICES.values():
            task = rec.get("update")
            if not isinstance(task, dict) or task.get("sha256") != sha:
                continue
            if task.get("status") not in ("offered", "pending"):
                continue
            rec_ip = _norm_ip(rec.get("ip") or "")
            ip = _norm_ip(client_ip or "")
            if rec_ip and ip and rec_ip != ip:
                continue
            task["status"] = "downloaded"
            task["downloaded_at"] = now
            task["downloaded_ip"] = ip
            changed = True
        if changed:
            _save_devices_unlocked()


def _failed_adb_shas():
    d = os.path.join(UPDATES_DIR, "adb")
    shas = set()
    try:
        for name in os.listdir(d):
            if name.endswith(".failed.log"):
                shas.add(name[:-len(".failed.log")])
    except OSError:
        pass
    return shas


def _cleanup_updates():
    try:
        failed = _failed_adb_shas()
        files = [os.path.join(UPDATES_DIR, n) for n in os.listdir(UPDATES_DIR)
                 if n.endswith(".apk")]
        files.sort(key=lambda f: os.path.getmtime(f), reverse=True)
        kept = 0
        for path in files:
            sha = os.path.basename(path)[:-4]
            if sha in failed:
                continue
            if kept < UPDATE_KEEP_FILES:
                kept += 1
                continue
            try:
                os.remove(path)
            except OSError:
                pass
        # 文件删了，索引也要跟着收口，否则列表会残留失效条目
        index = _load_updates_index()
        alive = [it for it in index if _update_file_exists(it.get("sha256"))]
        if len(alive) != len(index):
            _save_updates_index(alive)
    except OSError:
        pass


def create_update_task(key, data=None, filename="update.apk", force=False, sha_hint=""):
    sha = (sha_hint or "").strip().lower()
    if sha:
        if not re.fullmatch(r"[0-9a-f]{64}", sha):
            raise DeviceError("BAD_SHA")
        path = os.path.join(UPDATES_DIR, sha + ".apk")
        if not os.path.isfile(path):
            raise DeviceError("APK_NOT_FOUND")
        size = os.path.getsize(path)
        meta = next((it for it in _load_updates_index() if it.get("sha256") == sha), {})
        name = _text(meta.get("original_name") or filename, 120) or "update.apk"
    else:
        if not data:
            raise DeviceError("APK_EMPTY")
        if len(data) > MAX_BODY_APK:
            raise DeviceError("APK_TOO_LARGE")
        sha = hashlib.sha256(data).hexdigest()
        os.makedirs(UPDATES_DIR, exist_ok=True)
        path = os.path.join(UPDATES_DIR, sha + ".apk")
        if not os.path.isfile(path):
            tmp = path + ".part"
            with open(tmp, "wb") as f:
                f.write(data)
            os.replace(tmp, path)
        size = len(data)
        name = _text(filename, 120) or "update.apk"
        _remember_update(sha, name, size)
    task = {
        "id": sha[:16],
        "sha256": sha,
        "size": size,
        "name": name,
        "original_name": name,
        "force": bool(force),
        "created_at": _now_ms(),
        "status": "pending",
        "reason": "",
        "offered_at": 0,
        "downloaded_at": 0,
        "finished_at": 0,
        "attempts": 0,
        "version": "",
        "source": "remote",
    }
    with DEVICES_LOCK:
        rec = DEVICES.get(key)
        if not rec:
            raise DeviceError("DEVICE_NOT_FOUND")
        rec["update"] = task
        _save_devices_unlocked()
    _cleanup_updates()
    return task


def _optional_bool(payload, key):
    if key not in payload:
        return None
    return _as_bool(payload.get(key))


def _safe_int(value):
    try:
        return int(value or 0)
    except Exception:
        return 0


def _battery_state(payload):
    """旧客户端没有该字段时返回空串，页面显示未知。"""
    if "battery_state" not in payload:
        return ""
    value = _text(payload.get("battery_state"), 20).upper()
    return value if value in ("IGNORED", "NOT_IGNORED", "UNSUPPORTED", "UNKNOWN") else "UNKNOWN"


def _service_state(payload):
    if "service_state" not in payload:
        return ""
    value = _text(payload.get("service_state"), 20).upper()
    return value if value in ("RUNNING", "IDLE", "STALE", "STOPPED") else "UNKNOWN"


def _adb_state(payload):
    if "adb_state" not in payload:
        return ""
    value = _text(payload.get("adb_state"), 20).upper()
    return value if value in ("ENABLED", "DISABLED", "UNKNOWN") else "UNKNOWN"


def _adb_port(payload):
    if "adb_port_5555" not in payload:
        return None
    value = payload.get("adb_port_5555")
    if value is None:
        return None
    return _as_bool(value)


def touch_fetch_device(child_id, client_ip):
    """旧 App 没有心跳时，用取题行为建立/刷新设备记录。"""
    child_id = _text(child_id, 128)
    client_ip = _norm_ip(client_ip)
    if not child_id and not client_ip:
        return
    now = _now_ms()
    with DEVICES_LOCK:
        key = _device_key_for_fetch(child_id, client_ip)
        rec = dict(DEVICES.get(key) or {})
        rec.setdefault("device_id", "")
        rec.setdefault("source", "fetch")
        rec.setdefault("permissions_reported", False)
        rec.setdefault("web_port", 0)
        rec.setdefault("web_enabled", False)
        rec.setdefault("manual_port", 0)
        rec.setdefault("first_seen", now)
        rec["key"] = key
        rec["child_id"] = child_id or rec.get("child_id", "")
        rec["ip"] = client_ip or rec.get("ip", "")
        rec["last_fetch"] = now
        if not rec.get("has_heartbeat"):
            rec["has_heartbeat"] = False
        DEVICES[key] = rec
        _save_devices_unlocked()


def delete_device(key):
    with DEVICES_LOCK:
        if key not in DEVICES:
            raise DeviceError("DEVICE_NOT_FOUND")
        DEVICES.pop(key, None)
        _save_devices_unlocked()


def merge_devices(source_key, target_key):
    """手动合并两条设备记录，保留 target_key，删除 source_key。"""
    if not source_key or not target_key or source_key == target_key:
        raise DeviceError("MERGE_KEYS_INVALID")
    with DEVICES_LOCK:
        src = DEVICES.get(source_key)
        dst = DEVICES.get(target_key)
        if not src or not dst:
            raise DeviceError("DEVICE_NOT_FOUND")
        src = dict(src); dst = dict(dst)
        def _num(rec, name):
            try: return int(rec.get(name) or 0)
            except Exception: return 0
        def _later(src_rec, dst_rec, field):
            return src_rec.get(field) if _num(src_rec, field) > _num(dst_rec, field) else dst_rec.get(field)
        first_src = _num(src, "first_seen"); first_dst = _num(dst, "first_seen")
        dst["first_seen"] = min([x for x in (first_src, first_dst) if x > 0] or [0])
        dst["last_fetch"] = max(_num(src, "last_fetch"), _num(dst, "last_fetch"))
        dst["last_seen"] = max(_num(src, "last_seen"), _num(dst, "last_seen"))
        probe_src = _num(src, "last_web_probe"); probe_dst = _num(dst, "last_web_probe")
        if probe_src > probe_dst:
            dst["last_web_probe"] = src.get("last_web_probe")
            dst["last_web_ok"] = src.get("last_web_ok")
        dst["last_ping_ok"] = (src.get("last_ping_ok") if probe_src > probe_dst
                                else dst.get("last_ping_ok"))
        dst["manual_port"] = int(dst.get("manual_port") or 0) or int(src.get("manual_port") or 0)
        for field in ("child_id", "ip", "model", "app_version", "android_id",
                      "web_port", "web_enabled", "web_listening", "web_refresh_token"):
            if not dst.get(field) and src.get(field):
                dst[field] = src.get(field)
        if src.get("has_heartbeat") and not dst.get("has_heartbeat"):
            for field in ("device_id", "source", "has_heartbeat", "web_port", "web_enabled",
                          "web_listening", "web_refresh_token",
                          "accessibility_enabled", "notification_access_enabled",
                          "overlay_allowed", "notifications_allowed",
                          "battery_state", "service_state", "service_heartbeat_at",
                          "android_version", "android_sdk", "adb_state", "adb_port_5555",
                          "device_owner", "profile_owner", "uninstall_blocked",
                          "home_mode", "mode_reported",
                          "permissions_reported", "child_mode"):
                dst[field] = src.get(field)
        elif src.get("has_heartbeat"):
            dst["has_heartbeat"] = True
            dst["source"] = "heartbeat"
            if _num(src, "last_seen") >= _num(dst, "last_seen"):
                for field in ("battery_state", "service_state", "service_heartbeat_at",
                              "android_version", "android_sdk", "adb_state", "adb_port_5555",
                              "device_owner", "profile_owner", "uninstall_blocked",
                              "home_mode", "mode_reported", "full_screen_intent_allowed"):
                    dst[field] = src.get(field)
        if not dst.get("permissions_reported") and src.get("permissions_reported"):
            for field in ("accessibility_enabled", "notification_access_enabled",
                          "overlay_allowed", "notifications_allowed",
                          "full_screen_intent_allowed", "permissions_reported"):
                dst[field] = src.get(field)
        if not dst.get("display_name") and src.get("display_name"):
            dst["display_name"] = src.get("display_name")
        final_key = target_key
        if dst.get("has_heartbeat") and dst.get("device_id"):
            final_key = str(dst.get("device_id"))
            dst["key"] = final_key
        DEVICES.pop(target_key, None)
        DEVICES.pop(source_key, None)
        dst["probe_epoch"] = int(max(int(src.get("probe_epoch") or 0),
                                     int(dst.get("probe_epoch") or 0))) + 1
        dst["probe_pending"] = True
        DEVICES[final_key] = dst
        _save_devices_unlocked()
        PROBE_WAKE.set()
        return dst


def _web_url(rec):
    ip = str(rec.get("ip") or "").strip()
    if not ip:
        return ""
    port = int(rec.get("web_port") or 0) or int(rec.get("manual_port") or 0) or 8080
    if ":" in ip and not ip.startswith("["):
        ip = "[" + ip + "]"
    return "http://%s:%d/" % (ip, port)


def _web_status(rec, now):
    """返回 (状态码, 展示文案, 使用端口)，前端按状态码着色。"""
    has_hb = bool(rec.get("has_heartbeat"))
    hb_port = int(rec.get("web_port") or 0)
    port = hb_port or int(rec.get("manual_port") or 0) or 8080
    if has_hb:
        last_seen = int(rec.get("last_seen") or 0)
        app_online = last_seen > 0 and now - last_seen <= HEARTBEAT_TIMEOUT_MS
        if not app_online:
            return "WEB_PAUSED", devices_msg("status", "WEB_PAUSED"), port
        if not _as_bool(rec.get("web_enabled")):
            return "WEB_OFF", devices_msg("status", "WEB_OFF"), port
        ok = rec.get("last_web_ok")
        if ok is None:
            return "WEB_PROBING", devices_msg("status", "WEB_PROBING"), port
        if hb_port:
            if ok is True:
                return "WEB_ON", devices_msg("status", "WEB_ON"), port
            return "WEB_ON_ERROR", devices_msg("status", "WEB_ON_ERROR"), port
        return "WEB_UNKNOWN", devices_msg("status", "WEB_UNKNOWN"), port
    ok = rec.get("last_web_ok")
    if ok is None:
        return "WEB_PROBING", devices_msg("status", "WEB_PROBING"), port
    if ok is True:
        return "WEB_ON", devices_msg("status", "WEB_ON"), port
    return "WEB_UNKNOWN", devices_msg("status", "WEB_UNKNOWN"), port


def _device_view(rec, now):
    last_seen = int(rec.get("last_seen") or 0)
    last_fetch = int(rec.get("last_fetch") or 0)
    has_hb = bool(rec.get("has_heartbeat"))
    web_ok = rec.get("last_web_ok") is True
    ping_ok = rec.get("last_ping_ok") is True
    device_only_online = False
    if has_hb:
        app_online = last_seen > 0 and now - last_seen <= HEARTBEAT_TIMEOUT_MS
        app_state = "ONLINE" if app_online else "OFFLINE"
        app_label = devices_msg("status", app_state)
        device_only_online = (not app_online) and ping_ok
        if app_online:
            device_state = "ONLINE"
        elif device_only_online:
            device_state = "DEVICE_ONLY_ONLINE"
        else:
            device_state = "OFFLINE"
        device_label = devices_msg("status", device_state)
        old_client = False
    else:
        app_online = ((last_fetch > 0 and now - last_fetch <= FETCH_TIMEOUT_MS)
                      or web_ok or ping_ok)
        app_state = "NO_HEARTBEAT"
        app_label = devices_msg("status", "NO_HEARTBEAT")
        device_state = "OLD_ONLINE" if app_online else "OFFLINE"
        device_label = devices_msg("status", device_state)
        old_client = True
    web_state, web_status, port = _web_status(rec, now)
    perms = {
        "accessibility": _as_bool(rec.get("accessibility_enabled")),
        "notification_access": _as_bool(rec.get("notification_access_enabled")),
        "overlay": _as_bool(rec.get("overlay_allowed")),
        "notifications": _as_bool(rec.get("notifications_allowed")),
        # 老客户端没有这个字段：保持 None（未知），不要当成关闭
        "full_screen_intent": (None if rec.get("full_screen_intent_allowed") is None
                               else _as_bool(rec.get("full_screen_intent_allowed"))),
        "device_owner": rec.get("device_owner"),
        "profile_owner": rec.get("profile_owner"),
        "uninstall_blocked": rec.get("uninstall_blocked"),
    }
    return {
        "key": rec.get("key") or "",
        "device_id": rec.get("device_id") or "",
        "child_id": rec.get("child_id") or "",
        "model": rec.get("model") or devices_msg("status", "UNKNOWN_DEVICE"),
        "display_name": rec.get("display_name") or "",
        "app_version": rec.get("app_version") or "",
        "ip": rec.get("ip") or "",
        "web_port": int(rec.get("web_port") or 0) or int(rec.get("manual_port") or 0) or 8080,
        "web_enabled": _as_bool(rec.get("web_enabled")),
        "web_listening": _as_bool(rec.get("web_listening")),
        "refresh_supported": bool(rec.get("web_refresh_token")),
        "web_url": _web_url(rec),
        "last_seen": last_seen,
        "first_seen": int(rec.get("first_seen") or 0),
        "last_fetch": last_fetch,
        "last_web_probe": int(rec.get("last_web_probe") or 0),
        "app_online": app_online,
        "device_only_online": device_only_online,
        "app_label": app_label,
        "device_label": device_label,
        "app_state": app_state,
        "device_state": device_state,
        "web_state": web_state,
        "app_old": old_client,
        "has_heartbeat": has_hb,
        "web_status": web_status,
        "can_edit_port": not (has_hb and int(rec.get("web_port") or 0) > 0),
        "permissions_reported": bool(rec.get("permissions_reported")),
        "permissions_stale": has_hb and not app_online,
        "permissions": perms,
        "home_mode": rec.get("home_mode") if rec.get("mode_reported") else None,
        "child_mode": rec.get("child_mode") if rec.get("mode_reported") else None,
        "mode": rec.get("mode") or "",
        "schedule_mode": rec.get("schedule_mode"),
        "effective_mode": rec.get("effective_mode") or "",
        "battery_state": rec.get("battery_state") or "",
        # 设备离线时后台服务的心跳已过期，不能再显示“运行中”
        "service_state": ("STALE" if not app_online else (rec.get("service_state") or "")),
        "service_state_raw": rec.get("service_state") or "",
        "android_version": rec.get("android_version") or "",
        "android_sdk": _safe_int(rec.get("android_sdk")),
        "adb_state": rec.get("adb_state") or "",
        "adb_port_5555": rec.get("adb_port_5555"),
        "service_heartbeat_at": _safe_int(rec.get("service_heartbeat_at")),
        "device_owner": rec.get("device_owner"),
        "profile_owner": rec.get("profile_owner"),
        "update_supported": rec.get("update_supported") is True,
        "update": _update_view(rec.get("update")),
        "version_code": _safe_int(rec.get("version_code")),
        "last_upgrade": _last_upgrade_view(rec),
        "foreground": rec.get("foreground") or {},
        "playing": rec.get("playing") or {},
        "status": rec.get("status") or {},
    }


def _adb_binary():
    env = os.environ.get("ADB_PATH", "").strip()
    if env:
        return env
    names = ["adb.exe", "adb"] if platform.system().lower() == "windows" else ["adb"]
    base = os.path.join(DIR, "tools", "platform-tools")
    arch = "%s-%s" % (platform.system().lower(), platform.machine().lower())
    for d in (base, os.path.join(base, arch)):
        for name in names:
            path = os.path.join(d, name)
            if os.path.isfile(path):
                return path
    return shutil.which("adb") or ""


def _ensure_adb_key():
    """把容器/工作区里的 adbkey 复制到 $HOME/.android（adb 只认这个路径）。"""
    src = os.path.join(DIR, "tools", "platform-tools", "adbkey", "adbkey")
    if not os.path.isfile(src):
        return
    home = os.path.expanduser("~")
    dst_dir = os.path.join(home, ".android")
    try:
        os.makedirs(dst_dir, exist_ok=True)
        dst = os.path.join(dst_dir, "adbkey")
        if os.path.isfile(dst):
            with open(src, "rb") as a, open(dst, "rb") as b:
                if a.read() == b.read():
                    return
        shutil.copyfile(src, dst)
        try:
            os.chmod(dst, 0o600)
        except OSError:
            pass
        pub_src = src + ".pub"
        if os.path.isfile(pub_src):
            shutil.copyfile(pub_src, dst + ".pub")
    except OSError as e:
        sys.stderr.write("[ADB_KEY_FAILED] %r\n" % (e,))


def _adb_run(args, timeout=15):
    binary = _adb_binary()
    if not binary:
        raise DeviceError("ADB_BINARY_MISSING")
    _ensure_adb_key()
    try:
        proc = subprocess.run([binary] + list(args), capture_output=True, text=True,
                              timeout=timeout, encoding="utf-8", errors="replace")
    except subprocess.TimeoutExpired:
        raise DeviceError("ADB_TIMEOUT")
    except Exception as e:
        raise DeviceError("ADB_FAILED", detail=str(e))
    return proc.returncode, proc.stdout or "", proc.stderr or ""


def _adb_startup_check():
    """启动时只读检查 adb 是否可用，并输出日志。"""
    global ADB_AVAILABLE
    binary = _adb_binary()
    if not binary:
        ADB_AVAILABLE = False
        print(devices_msg("logs", "ADB_MISSING"), flush=True)
        return
    ADB_AVAILABLE = True
    print(devices_msg("logs", "ADB_INSTALLED", path=binary), flush=True)
    try:
        code, out, err = _adb_run(["version"], timeout=5)
        detail = ((out or "") + (err or "")).strip().splitlines()
        if code == 0 and detail:
            print(devices_msg("logs", "ADB_VERSION", detail=detail[0]), flush=True)
        else:
            print(devices_msg("logs", "ADB_CHECK_FAILED",
                              detail=(detail[0] if detail else "exit %s" % code)), flush=True)
    except DeviceError as e:
        print(devices_msg("logs", "ADB_CHECK_FAILED", detail=str(e)), flush=True)


def _probe_adb(ip):
    try:
        with socket.create_connection((ip, 5555), timeout=1.5):
            return True
    except Exception:
        return False


def _adb_commands():
    try:
        raw = read_asset("adb-commands.json", ADB_COMMANDS_FILE).decode("utf-8")
        return json.loads(raw)
    except Exception as e:
        raise DeviceError("ADB_FAILED", detail="commands.json: %s" % e)


def _rom_rules():
    global _ROM_RULES_CACHE
    if _ROM_RULES_CACHE is not None:
        return _ROM_RULES_CACHE
    try:
        raw = read_asset("device-rom-rules.json", ROM_RULES_FILE).decode("utf-8")
        _ROM_RULES_CACHE = json.loads(raw)
    except Exception:
        _ROM_RULES_CACHE = {}
    return _ROM_RULES_CACHE


def _rom_match(pattern, value):
    if not pattern:
        return True
    p = str(pattern).strip().upper()
    v = str(value or "").strip().upper()
    if p == "*":
        return True
    if p.endswith("*"):
        return v.startswith(p[:-1])
    return p == v


def _rom_rule_for(record):
    rules = (_rom_rules().get("rules") or []) if isinstance(_rom_rules(), dict) else []
    manufacturer = record.get("manufacturer") or ""
    model = record.get("model") or ""
    for rule in rules:
        if not isinstance(rule, dict):
            continue
        match = rule.get("match") or {}
        if _rom_match(match.get("manufacturer"), manufacturer) and _rom_match(match.get("model"), model):
            return rule
    return None


def _apply_rom_adb(record, permission, cfg):
    rule = _rom_rule_for(record)
    if not rule:
        return cfg
    overrides = (rule.get("adb") or {}).get(permission)
    if not isinstance(overrides, dict):
        return cfg
    merged = dict(cfg)
    for key in ("on", "off", "pre", "fallback_on", "fallback_off"):
        if key in overrides:
            merged[key] = overrides[key]
    return merged


def _adb_section(commands, permission, sdk):
    perm = (commands.get("permissions") or {}).get(permission)
    if not isinstance(perm, dict):
        raise DeviceError("ADB_PERMISSION_INVALID")
    sections = perm.get("sdk") or {}
    best = None
    for key in sections:
        try:
            value = int(key)
        except Exception:
            continue
        if value <= sdk and (best is None or value > best):
            best = value
    if best is None:
        raise DeviceError("ADB_UNSUPPORTED_SDK")
    cfg = dict(sections[str(best)])
    for key in ("off_action", "label"):
        if key in perm:
            cfg[key] = perm[key]
    return cfg


def _adb_fill(parts, values):
    out = []
    for part in parts:
        text = str(part)
        for name, value in values.items():
            text = text.replace("{" + name + "}", str(value))
        out.append(text)
    return out


def _adb_shell(addr, parts, timeout=15):
    return _adb_run(["-s", addr, "shell"] + parts, timeout=timeout)


def _adb_run_commands(addr, commands, values, timeout=15):
    """执行一条或多条命令，返回 [(code, out, err), ...]。"""
    results = []
    if not commands:
        return results
    if isinstance(commands[0], str):
        commands = [commands]
    for cmd in commands:
        results.append(_adb_shell(addr, _adb_fill(cmd, values), timeout=timeout))
    return results


def _adb_verify_once(addr, permission, action, values, sdk=0):
    on = action == "on"
    if permission == "accessibility":
        _, out, _ = _adb_run(["-s", addr, "shell", "settings", "get", "secure",
                              "enabled_accessibility_services"], timeout=8)
        text = out or ""
        found = any(x and x in text for x in
                    (values.get("a11y_service"), values.get("a11y_short")))
        return found == on, text.strip()[:120]
    if permission == "notification_access":
        _, out, _ = _adb_run(["-s", addr, "shell", "settings", "get", "secure",
                              "enabled_notification_listeners"], timeout=8)
        listener = values.get("listener") or ""
        text = out or ""
        return (listener in text) == on, text.strip()[:120]
    if permission == "overlay":
        _, out, _ = _adb_run(["-s", addr, "shell", "appops", "get",
                              values.get("pkg") or "", "SYSTEM_ALERT_WINDOW"], timeout=8)
        text = (out or "").strip()
        low = text.lower()
        if "allow" in low:
            app_ok = True
        elif "deny" in low:
            app_ok = False
        else:
            return None, text[:120]
        # Android 10+ 以 appops 为准；7-9 还需要包级权限真正 granted。
        if sdk and sdk < 29:
            _, dump, _ = _adb_run(["-s", addr, "shell", "dumpsys", "package",
                                   values.get("pkg") or ""], timeout=8)
            match = re.search(r"SYSTEM_ALERT_WINDOW:\s*granted=(true|false)", dump or "")
            if match:
                granted = match.group(1) == "true"
                return (app_ok == on) and (granted == on), text[:100] + " / granted=" + match.group(1)
        return app_ok == on, text[:120]
    if permission == "battery":
        _, out, _ = _adb_run(["-s", addr, "shell", "dumpsys", "deviceidle",
                              "whitelist"], timeout=8)
        text = out or ""
        present = (values.get("pkg") or "") in text
        return present == on, ("whitelisted" if present else "not whitelisted")
    if permission == "notifications":
        _, out, _ = _adb_run(["-s", addr, "shell", "pm", "check-permission",
                              values.get("pkg") or "",
                              "android.permission.POST_NOTIFICATIONS"], timeout=8)
        text = (out or "").strip().lower()
        if text == "granted":
            return on, "granted"
        if text == "denied":
            return not on, "denied"
        _, dump, _ = _adb_run(["-s", addr, "shell", "dumpsys", "package",
                               values.get("pkg") or ""], timeout=8)
        for line in (dump or "").splitlines():
            if "POST_NOTIFICATIONS" in line and "granted=" in line:
                granted = "granted=true" in line
                return granted == on, line.strip()[:120]
        return None, text[:120]
    return None, ""


def _adb_verify(addr, permission, action, values, sdk=0):
    """回读系统状态；最多重试 4 次，返回 (结果, 观察值)。"""
    last = ""
    for _ in range(4):
        try:
            result, last = _adb_verify_once(addr, permission, action, values, sdk)
        except DeviceError:
            return None, last
        if result is not False:
            return result, last
        time.sleep(0.6)
    return False, last


def _adb_wait_device(addr, attempts=2):
    """等待 adb 进入精确的 device 状态；offline 时断开重连。"""
    last = ""
    for attempt in range(attempts):
        if attempt:
            _adb_run(["disconnect", addr], timeout=5)
        _adb_run(["connect", addr], timeout=8)
        for _ in range(10):
            _, out, err = _adb_run(["-s", addr, "get-state"], timeout=5)
            last = (out + err).strip().lower()
            if last == "device":
                return
            if "unauthorized" in last:
                _adb_run(["disconnect", addr], timeout=5)
                raise DeviceError("ADB_UNAUTHORIZED")
            if last:
                time.sleep(0.3)
    _adb_run(["disconnect", addr], timeout=5)
    raise DeviceError("ADB_TIMEOUT", detail=last or "offline")


def _adb_grant(record, permission, action):
    commands = _adb_commands()
    places = commands.get("placeholders") or {}
    values = dict(places)
    values["pkg"] = places.get("pkg") or "com.kidslock.app"

    ip = str(record.get("ip") or "")
    if not ip:
        raise DeviceError("ADB_FAILED", detail="device ip empty")
    if str(record.get("adb_state") or "") != "ENABLED":
        raise DeviceError("ADB_NOT_ENABLED")
    if not _probe_adb(ip):
        raise DeviceError("ADB_PORT_CLOSED")

    addr = ip + ":5555"
    with ADB_LOCK:
        _adb_wait_device(addr)

        try:
            _, sdk_out, _ = _adb_run(["-s", addr, "shell", "getprop", "ro.build.version.sdk"], timeout=8)
            sdk = int((sdk_out or "").strip() or 0)
            if sdk < 21 or sdk > 99:
                sdk = int(record.get("android_sdk") or 0)
            if sdk < 21:
                raise DeviceError("ADB_UNSUPPORTED_SDK")

            cfg = _apply_rom_adb(record, permission, _adb_section(commands, permission, sdk))
            if action == "on" and permission in ("device_owner", "profile_owner"):
                other = "profile_owner" if permission == "device_owner" else "device_owner"
                if _as_bool(record.get(other)):
                    raise DeviceError("OWNER_CONFLICT")
            if action == "off" and cfg.get("off_action") == "app_only":
                raise DeviceError("OWNER_RELEASE_IN_APP")
            _adb_run_commands(addr, cfg.get("pre") or [], values)

            if "read" in cfg:
                _, prev_out, _ = _adb_run(["-s", addr, "shell"] + _adb_fill(cfg["read"], values), timeout=10)
                prev = (prev_out or "").strip()
                if permission == "accessibility":
                    candidates = [values.get("a11y_service") or "", values.get("a11y_short") or ""]
                elif permission == "notification_access":
                    candidates = [values.get("listener") or ""]
                else:
                    candidates = [values.get("pkg") or ""]
                candidates = [x for x in candidates if x]

                if action == "on":
                    bound = False
                    for service in candidates:
                        items = [x for x in prev.split(":") if x]
                        if service not in items:
                            items.append(service)
                        _adb_shell(addr, _adb_fill(cfg["append"], {"value": ":".join(items)}))
                        if cfg.get("enable"):
                            _adb_shell(addr, _adb_fill(cfg["enable"], values))
                        _, check_out, _ = _adb_run(["-s", addr, "shell"] + _adb_fill(cfg["read"], values), timeout=10)
                        if service in (check_out or ""):
                            bound = True
                            break
                    if permission == "accessibility" and not bound:
                        raise DeviceError("ADB_FAILED", detail="无障碍服务未绑定")
                else:
                    items = [x for x in prev.split(":")
                             if x and values.get("pkg") not in x
                             and all(service not in x for service in candidates)]
                    if items:
                        _adb_shell(addr, _adb_fill(cfg["unwire"], {"value": ":".join(items)}))
                    elif cfg.get("delete"):
                        _adb_shell(addr, _adb_fill(cfg["delete"], values))
                    if cfg.get("disable"):
                        _adb_shell(addr, _adb_fill(cfg["disable"], values))
            else:
                key = "on" if action == "on" else "off"
                timeout = 60 if permission in ("device_owner", "profile_owner") else 15
                results = _adb_run_commands(addr, cfg.get(key) or [], values, timeout=timeout)
                results += _adb_run_commands(addr, cfg.get("fallback_" + key) or [],
                                             values, timeout=timeout)
                if permission in ("device_owner", "profile_owner") and action == "on":
                    text = "\n".join((out or "") + (err or "") for _, out, err in results).strip()
                    if "Success" not in text:
                        raise DeviceError("ADB_FAILED",
                                          detail=text[:300] or "dpm 未返回 Success")
            time.sleep(0.4)
            if permission in ("device_owner", "profile_owner"):
                return sdk
            verified, detail = _adb_verify(addr, permission, action, values, sdk)
            if verified is False:
                raise DeviceError("ADB_FAILED", detail="状态未生效（%s）" % detail)
            return sdk
        finally:
            _adb_run(["disconnect", addr], timeout=5)


def _web_sso_url(record):
    token = str(record.get("web_refresh_token") or "").strip()
    device_id = str(record.get("device_id") or record.get("key") or "").strip()
    base = _web_url(record)
    if not token or not device_id or not base:
        raise DeviceError("WEB_SSO_UNAVAILABLE")
    expires = int(time.time() * 1000) + 60 * 1000
    nonce = secrets.token_hex(8)
    payload = "%s|%d|%s" % (device_id, expires, nonce)
    payload_b64 = base64.urlsafe_b64encode(payload.encode("utf-8")).decode("ascii").rstrip("=")
    key = hmac.new(token.encode("utf-8"), b"kidslock-web-sso", hashlib.sha256).hexdigest()
    sig = hmac.new(key.encode("utf-8"), payload_b64.encode("ascii"),
                   hashlib.sha256).digest()
    sig_b64 = base64.urlsafe_b64encode(sig).decode("ascii").rstrip("=")
    return base + "#sso=" + payload_b64 + "." + sig_b64


def _save_update_apk(data, filename):
    if not data:
        raise DeviceError("APK_EMPTY")
    if len(data) > MAX_BODY_APK:
        raise DeviceError("APK_TOO_LARGE")
    sha = hashlib.sha256(data).hexdigest()
    os.makedirs(UPDATES_DIR, exist_ok=True)
    path = os.path.join(UPDATES_DIR, sha + ".apk")
    if not os.path.isfile(path):
        tmp = path + ".part"
        with open(tmp, "wb") as f:
            f.write(data)
        os.replace(tmp, path)
    name = _text(filename, 120) or "update.apk"
    _remember_update(sha, name, len(data))
    return sha, path, name, len(data)


def _adb_install_apk(record, apk_path, timeout=180):
    ip = str(record.get("ip") or "")
    if not ip:
        raise DeviceError("ADB_FAILED", detail="device ip empty")
    if not _adb_binary():
        raise DeviceError("ADB_BINARY_MISSING")
    if not _probe_adb(ip):
        raise DeviceError("ADB_PORT_CLOSED")
    addr = ip + ":5555"
    remote = "/data/local/tmp/kidslock-adb.apk"
    output = []
    with ADB_LOCK:
        _adb_wait_device(addr)
        try:
            code, out, err = _adb_run(["push", apk_path, remote], timeout=120)
            output.append((out or "") + (err or ""))
            if code != 0:
                raise DeviceError("ADB_INSTALL_FAILED", detail="push failed")
            code, out, err = _adb_run(["-s", addr, "shell", "pm", "install", "-r", remote],
                                      timeout=timeout)
            output.append((out or "") + (err or ""))
            if code != 0 or "Success" not in (out or ""):
                raise DeviceError("ADB_INSTALL_FAILED",
                                  detail=((out or "") + (err or "")).strip()[:300])
        finally:
            _adb_run(["-s", addr, "shell", "rm", "-f", remote], timeout=10)
            _adb_run(["disconnect", addr], timeout=5)
    return "\n".join(x for x in output if x).strip()


def _adb_fail_log_path(sha):
    d = os.path.join(UPDATES_DIR, "adb")
    os.makedirs(d, exist_ok=True)
    return os.path.join(d, sha + ".failed.log")


def _keep_adb_fail_logs(sha, text):
    path = _adb_fail_log_path(sha)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    try:
        logs = sorted(
            [os.path.join(UPDATES_DIR, "adb", n) for n in os.listdir(os.path.join(UPDATES_DIR, "adb"))
             if n.endswith(".failed.log")],
            key=lambda p: os.path.getmtime(p), reverse=True)
        for old in logs[5:]:
            try:
                os.remove(old)
            except OSError:
                pass
    except OSError:
        pass


def devices_payload():
    now = _now_ms()
    with DEVICES_LOCK:
        items = list(DEVICES.values())
    views = [_device_view(rec, now) for rec in items]
    views.sort(key=lambda x: (int(x.get("first_seen") or 0), str(x.get("key") or "")))
    return {"ok": True, "version": VERSION, "devices": views,
            "adb_available": bool(_adb_binary())}


def clear_devices():
    with DEVICES_LOCK:
        DEVICES.clear()
        _save_devices_unlocked()


DEVICE_NAME_MAX = 40


def set_display_name(key, name):
    """自定义设备名；空串或纯空白表示恢复原始命名（model）。"""
    text = str(name or "")
    # 去掉控制字符与首尾空白，纯空白等于留空
    text = "".join(ch for ch in text if ch >= " " and ch != "\x7f").strip()
    if len(text) > DEVICE_NAME_MAX:
        raise DeviceError("DEVICE_NAME_TOO_LONG", detail=DEVICE_NAME_MAX)
    with DEVICES_LOCK:
        rec = DEVICES.get(key)
        if not rec:
            raise DeviceError("DEVICE_NOT_FOUND")
        rec["display_name"] = text
        _save_devices_unlocked()
    return text


def set_manual_port(key, port):
    try:
        port = int(port)
    except (TypeError, ValueError):
        raise DeviceError("PORT_INVALID", detail="1024~65535")
    if port < 1024 or port > 65535:
        raise DeviceError("PORT_INVALID", detail="1024~65535")
    with DEVICES_LOCK:
        rec = DEVICES.get(key)
        if not rec:
            raise DeviceError("DEVICE_NOT_FOUND")
        if rec.get("has_heartbeat") and int(rec.get("web_port") or 0) > 0:
            raise DeviceError("HEARTBEAT_PORT_LOCKED")
        if int(rec.get("manual_port") or 0) != port:
            rec["manual_port"] = port
            rec["probe_epoch"] = int(rec.get("probe_epoch") or 0) + 1
            rec["last_web_ok"] = None
            rec["last_web_probe"] = 0
            rec["probe_pending"] = True
            _save_devices_unlocked()
            PROBE_WAKE.set()


def _probe_web(ip, port):
    try:
        with socket.create_connection((ip, int(port)), timeout=1.5):
            return True
    except Exception:
        return False


def _probe_ping(ip):
    if not PING_AVAILABLE or not ip:
        return None
    if PING_BACKEND == "ping3":
        return _run_ping3(ip)
    return _run_system_ping(ip)


def _probe_loop():
    PROBE_WAKE.wait(5)
    while True:
        PROBE_WAKE.clear()
        try:
            with DEVICES_LOCK:
                keys = list(DEVICES.keys())
            for key in keys:
                with DEVICES_LOCK:
                    rec = dict(DEVICES.get(key) or {})
                ip = str(rec.get("ip") or "")
                if not ip:
                    continue
                epoch = int(rec.get("probe_epoch") or 0)
                now = _now_ms()
                has_hb = bool(rec.get("has_heartbeat"))
                hb_port = int(rec.get("web_port") or 0)
                last_seen = int(rec.get("last_seen") or 0)
                heartbeat_online = (has_hb and last_seen > 0
                                    and now - last_seen <= HEARTBEAT_TIMEOUT_MS)
                if has_hb and not heartbeat_online:
                    web_ok = None
                elif not (has_hb and not _as_bool(rec.get("web_enabled"))):
                    port = hb_port or int(rec.get("manual_port") or 0) or 8080
                    web_ok = _probe_web(ip, port)
                else:
                    web_ok = None
                ping_ok = _probe_ping(ip)
                with DEVICES_LOCK:
                    cur = DEVICES.get(key)
                    if cur is not None and int(cur.get("probe_epoch") or 0) == epoch:
                        cur["last_web_probe"] = now
                        cur["last_web_ok"] = web_ok
                        cur["last_ping_ok"] = ping_ok
                        cur["probe_pending"] = False
                        _save_devices_unlocked()
        except Exception as e:
            print(devices_msg("logs", "PROBE_FAILED", detail=e), flush=True)
        PROBE_WAKE.wait(PROBE_INTERVAL_SEC)


def start_probe_thread():
    threading.Thread(target=_probe_loop, name="device-probe", daemon=True).start()
    for key in PING_LOG_KEYS:
        print(devices_msg("logs", key), flush=True)


def _save_mastery_unlocked():
    """原子写入 mastery.json；调用方必须持有 MASTERY_LOCK。"""
    fd, tmp_path = tempfile.mkstemp(prefix="mastery.", suffix=".tmp", dir=DIR)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(mastery, f, ensure_ascii=False, indent=1)
            f.flush(); os.fsync(f.fileno())
        os.replace(tmp_path, MASTERY_FILE)
    finally:
        if os.path.exists(tmp_path):
            try: os.remove(tmp_path)
            except Exception: pass


def _save_selection_unlocked():
    """原子写入 selection.json；调用方必须持有 SELECTION_LOCK。"""
    fd, tmp_path = tempfile.mkstemp(prefix="selection.", suffix=".tmp", dir=DIR)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(selection, f, ensure_ascii=False, indent=1)
            f.flush(); os.fsync(f.fileno())
        os.replace(tmp_path, SELECTION_FILE)
    finally:
        if os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except Exception:
                pass


def today_str():
    """返回本地日期字符串 YYYY-MM-DD。"""
    return __import__("datetime").date.today().isoformat()


# ==================== 题库快照与持久化 ====================
def _snapshot():
    """在锁内返回题库深拷贝，避免调用方直接修改共享状态。"""
    with BANK_LOCK:
        return json.loads(json.dumps(BANK_DATA, ensure_ascii=False))


def _backup_bank_unlocked() -> None:
    """把当前题库原子复制为 questions.json.bak；调用方必须持有 BANK_LOCK。"""
    if not os.path.exists(BANK):
        return
    fd, tmp_path = tempfile.mkstemp(prefix="questions.", suffix=".bak.tmp", dir=DIR)
    try:
        with open(BANK, "rb") as src, os.fdopen(fd, "wb") as dst:
            dst.write(src.read())
            dst.flush(); os.fsync(dst.fileno())
        os.replace(tmp_path, BANK_BAK)
    except Exception:
        if os.path.exists(tmp_path):
            try: os.remove(tmp_path)
            except OSError: pass
        raise


def _save_bank_unlocked(data: dict, backup: bool = True) -> None:
    """写题库并更新内存；调用方必须先持有 BANK_LOCK。"""
    global BANK_DATA, QUESTIONS
    if not isinstance(data, dict) or not isinstance(data.get("questions"), list):
        raise ValueError(admin_msg("errors", "DATA_FORMAT_INVALID"))
    data = _ensure_subjects(data)
    if backup:
        _backup_bank_unlocked()
    fd, tmp_path = tempfile.mkstemp(prefix="questions.", suffix=".tmp", dir=DIR)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
            f.flush(); os.fsync(f.fileno())
        os.replace(tmp_path, BANK)
    except Exception:
        if os.path.exists(tmp_path):
            try: os.remove(tmp_path)
            except OSError: pass
        raise
    BANK_DATA = data
    QUESTIONS = data["questions"]


def _mutate_bank(mutate):
    """在 BANK_LOCK 内完成「深拷贝 → 修改 → 写盘」，避免读改写被并发覆盖。

    mutate(data) 就地修改题库副本，返回 (结果, 是否写盘)；
    抛出异常时不会写盘（例如校验失败）。
    """
    with BANK_LOCK:
        data = _ensure_subjects(json.loads(json.dumps(BANK_DATA, ensure_ascii=False)))
        result, should_save = mutate(data)
        if should_save:
            _save_bank_unlocked(data)
        return result


# ==================== 待复核（D-42） ====================
REVIEW_FIELDS = ("review_pending", "review_flag_at", "review_flag_by", "review_done_at")


def _flag_on(value) -> bool:
    """把 1/true/yes/on 解释为 True；缺省或其它值为 False。"""
    if value is True:
        return True
    if value is None:
        return False
    return str(value).strip().lower() in ("1", "true", "yes", "on")


def _carry_review_fields(new_q: dict, old_q: dict) -> None:
    """保存/导入时保留旧记录的复核字段：表单没带这些键时不能被清掉。"""
    for key in REVIEW_FIELDS:
        if key not in new_q and key in old_q:
            new_q[key] = old_q[key]


# ==================== 查重 ====================
_WS_RE = re.compile(r'\s+')
def _norm_text(s) -> str:
    """规范化用于查重的文本。"""
    return _WS_RE.sub(' ', str(s if s is not None else '').strip())

def _question_dup_key(q: dict) -> str:
    """生成单题查重键；选择题按选项集合排序。"""
    subject = _norm_text(q.get("subject", ""))
    stem = _norm_text(q.get("stem", ""))
    qtype = (q.get("type") or "choice").strip()
    if qtype == "bool":
        return subject + "||" + stem + "||<BOOL>"
    opts = sorted(_norm_text(o) for o in (q.get("options") or []) if _norm_text(o))
    return subject + "||" + stem + "||" + "|".join(opts)

def _import_dup_key(q: dict) -> str:
    """生成导入查重键，在单题键前加上年级。"""
    try:
        grade = int(q.get("grade", 0) or 0)
    except (ValueError, TypeError):
        grade = 0
    return str(grade) + "||" + _question_dup_key(q)




# ==================== 出题时选项乱序 ====================
def _shuffle_options_for_output(q: dict) -> dict:
    """返回题目副本；选择题选项乱序，判断题不变。"""
    q2 = dict(q)
    qtype = (q.get("type") or "choice").strip()
    if qtype == "choice":
        opts = list(q.get("options") or [])
        random.shuffle(opts)
        q2["options"] = opts
    return q2


# ==================== 学科操作 ====================
def op_add_subject(name: str, prefix: str):
    """新增学科并保存题库。"""
    name = (name or "").strip(); prefix = (prefix or "").strip().lower()
    if not name: raise AdminError("SUBJECT_NAME_REQUIRED", "name")
    if not prefix: raise AdminError("SUBJECT_PREFIX_REQUIRED", "prefix")
    if len(name) > MAX_LEN_SUBJECT:
        raise AdminError("FIELD_TOO_LONG", "name", field=FIELD_LABELS["name"], limit=MAX_LEN_SUBJECT)
    if len(prefix) > MAX_LEN_SUBJECT:
        raise AdminError("FIELD_TOO_LONG", "prefix", field=FIELD_LABELS["prefix"], limit=MAX_LEN_SUBJECT)
    if not re.fullmatch(r'[a-z][a-z0-9_]*', prefix):
        raise AdminError("SUBJECT_PREFIX_INVALID", "prefix")

    def mutate(data):
        if any(s.get("name") == name for s in data["subjects"]):
            raise AdminError("SUBJECT_EXISTS", "name", name=name)
        if any(s.get("prefix") == prefix for s in data["subjects"]):
            raise AdminError("SUBJECT_PREFIX_IN_USE", "prefix", prefix=prefix)
        data["subjects"].append({"name": name, "prefix": prefix})
        return {"name": name, "prefix": prefix}, True

    return _mutate_bank(mutate)


def op_update_subject(old_name: str, new_name: str, new_prefix: str):
    """重命名学科或修改前缀，并同步题目学科/ID。"""
    old_name = (old_name or "").strip(); new_name = (new_name or "").strip()
    new_prefix = (new_prefix or "").strip().lower()
    if not old_name: raise AdminError("ORIGINAL_SUBJECT_REQUIRED", "old_name")
    if not new_name: raise AdminError("SUBJECT_NAME_REQUIRED", "name")
    if not new_prefix: raise AdminError("SUBJECT_PREFIX_REQUIRED", "prefix")
    if len(new_name) > MAX_LEN_SUBJECT:
        raise AdminError("FIELD_TOO_LONG", "name", field=FIELD_LABELS["name"], limit=MAX_LEN_SUBJECT)
    if len(new_prefix) > MAX_LEN_SUBJECT:
        raise AdminError("FIELD_TOO_LONG", "prefix", field=FIELD_LABELS["prefix"], limit=MAX_LEN_SUBJECT)
    if not re.fullmatch(r'[a-z][a-z0-9_]*', new_prefix):
        raise AdminError("SUBJECT_PREFIX_INVALID", "prefix")

    def mutate(data):
        idx = None
        for i, s in enumerate(data["subjects"]):
            if s.get("name") == old_name: idx = i; break
        if idx is None: raise AdminError("SUBJECT_NOT_FOUND", "name", name=old_name)
        old_prefix = data["subjects"][idx].get("prefix", "")
        name_changed = (new_name != old_name); prefix_changed = (new_prefix != old_prefix)
        for i, s in enumerate(data["subjects"]):
            if i == idx: continue
            if name_changed and s.get("name") == new_name:
                raise AdminError("SUBJECT_EXISTS", "name", name=new_name)
            if prefix_changed and s.get("prefix") == new_prefix:
                raise AdminError("SUBJECT_PREFIX_IN_USE", "prefix", prefix=new_prefix)
        if name_changed:
            for q in data["questions"]:
                if q.get("subject") == old_name: q["subject"] = new_name
        renames = []
        if prefix_changed and old_prefix:
            old_re = re.compile(r'^' + re.escape(old_prefix) + r'(_|$)')
            for q in data["questions"]:
                if q.get("subject") != new_name: continue
                qid = q.get("id", "")
                if old_re.match(qid):
                    renames.append((q, new_prefix + qid[len(old_prefix):]))
            other_ids = {q.get("id") for q in data["questions"] if q.get("subject") != new_name}
            new_ids_set = set(); conflicts = []
            for _, nid in renames:
                if nid in other_ids or nid in new_ids_set: conflicts.append(nid)
                new_ids_set.add(nid)
            if conflicts:
                raise AdminError("ID_CONFLICT", "id", ids=", ".join(conflicts[:5]) + ("..." if len(conflicts) > 5 else ""))
            for q, nid in renames: q["id"] = nid
        data["subjects"][idx] = {"name": new_name, "prefix": new_prefix}
        result = {"name": new_name, "prefix": new_prefix,
                  "renamed": name_changed, "prefix_changed": prefix_changed,
                  "id_updated": len(renames) if prefix_changed and old_prefix else 0}
        return result, True

    return _mutate_bank(mutate)


def op_delete_subject(name: str):
    """删除空学科；学科下仍有题目时拒绝。"""
    name = (name or "").strip()
    if not name: raise AdminError("SUBJECT_NAME_REQUIRED", "name")

    def mutate(data):
        idx = None
        for i, s in enumerate(data["subjects"]):
            if s.get("name") == name: idx = i; break
        if idx is None: raise AdminError("SUBJECT_NOT_FOUND", "name", name=name)
        cnt = sum(1 for q in data["questions"] if q.get("subject") == name)
        if cnt > 0:
            raise AdminError("SUBJECT_IN_USE", "name", name=name, count=cnt)
        del data["subjects"][idx]
        return {"name": name, "deleted": True}, True

    return _mutate_bank(mutate)


# ==================== Excel ====================
EXCEL_COLUMNS = [
    ("ID", "id"), ("学科", "subject"), ("年级", "grade"), ("版本", "edition"),
    ("单元", "unit"), ("知识点", "knowledge"), ("题型", "type"), ("难度", "difficulty"),
    ("题目", "stem"), ("选项（用 | 分隔）", "options"), ("答案", "answer"),
    ("解析", "explanation"),
]
HEADER_NAMES = [c[0] for c in EXCEL_COLUMNS]
HEADER_TO_FIELD = {c[0]: c[1] for c in EXCEL_COLUMNS}


def export_questions_to_xlsx(data: dict) -> bytes:
    """把题库导出为 xlsx 字节流。"""
    if not HAS_OPENPYXL: raise RuntimeError(admin_msg("errors", "OPENPYXL_MISSING"))
    wb = Workbook(); ws = wb.active; ws.title = "题库"
    hf = Font(bold=True, color="FFFFFF", size=11)
    hfill = PatternFill("solid", fgColor="1D6F9C")
    center = Alignment(horizontal="center", vertical="center", wrap_text=True)
    thin = Side(style="thin", color="C8D8E4")
    border = Border(left=thin, right=thin, top=thin, bottom=thin)
    ws.append(HEADER_NAMES)
    for ci in range(1, len(HEADER_NAMES) + 1):
        c = ws.cell(row=1, column=ci)
        c.font = hf; c.fill = hfill; c.alignment = center; c.border = border
    for q in data.get("questions", []):
        row = []
        for _, f in EXCEL_COLUMNS:
            v = q.get(f, "")
            if f == "options": v = " | ".join(str(x) for x in (v or []))
            elif f == "type":
                tv = str(v or "").strip()
                v = {"choice": "选择题", "bool": "判断题"}.get(tv, v)
            elif v is None: v = ""
            row.append(v)
        ws.append(row)
    widths = [24,10,6,20,20,18,8,6,50,40,24,40]
    for i, w in enumerate(widths, start=1):
        ws.column_dimensions[get_column_letter(i)].width = w
    wrap = Alignment(vertical="top", wrap_text=True)
    for row in ws.iter_rows(min_row=2):
        for cell in row: cell.alignment = wrap; cell.border = border
    ws.freeze_panes = "A2"
    if data.get("meta"):
        ws2 = wb.create_sheet("meta"); ws2.append(["键", "值"])
        for k, v in data["meta"].items():
            if isinstance(v, (dict, list)): v = json.dumps(v, ensure_ascii=False)
            ws2.append([k, v])
        ws2.column_dimensions["A"].width = 24; ws2.column_dimensions["B"].width = 80
    if data.get("subjects"):
        ws3 = wb.create_sheet("学科"); ws3.append(["学科", "缩写词"])
        for s in data["subjects"]: ws3.append([s.get("name",""), s.get("prefix","")])
        ws3.column_dimensions["A"].width = 20; ws3.column_dimensions["B"].width = 16
    buf = io.BytesIO(); wb.save(buf); return buf.getvalue()


# 题型别名：只支持选择题与判断题，其余一律视为不支持
TYPE_ALIASES = {
    "choice": "choice", "选择题": "choice", "选择": "choice",
    "单选": "choice", "单选题": "choice",
    "bool": "bool", "judge": "bool", "判断题": "bool",
    "判断": "bool", "对错": "bool",
}


def normalize_question_type(value):
    """把题型别名归一到 choice/bool；无法识别返回空串（导入时跳过）。"""
    return TYPE_ALIASES.get(str(value or "").strip().lower(), "")


def parse_xlsx_to_questions(raw: bytes):
    """解析 xlsx，返回题目、meta、跳过空行数。"""
    if not HAS_OPENPYXL: raise RuntimeError(admin_msg("errors", "OPENPYXL_MISSING"))
    wb = load_workbook(io.BytesIO(raw), data_only=True)
    ws = wb.worksheets[0]
    rows = list(ws.iter_rows(values_only=True))
    if not rows: raise ValueError(admin_msg("errors", "IMPORT_XLSX_EMPTY_FILE"))
    header = [str(x).strip() if x is not None else "" for x in rows[0]]
    col_map = {}
    for i, h in enumerate(header):
        if h in HEADER_TO_FIELD: col_map[i] = HEADER_TO_FIELD[h]
    if "id" not in col_map.values(): raise ValueError(admin_msg("errors", "IMPORT_XLSX_NO_ID"))
    questions = []; skipped_blank = 0; skipped_type = 0
    for row in rows[1:]:
        if row is None or all(c is None or str(c).strip() == "" for c in row):
            skipped_blank += 1; continue
        rec = {}
        for ci, f in col_map.items():
            val = row[ci] if ci < len(row) else None
            if val is None: val = ""
            if f == "options":
                rec["options"] = [p.strip() for p in str(val).split(" | ") if p.strip()]
            elif f in ("grade", "difficulty"):
                try: rec[f] = int(val)
                except (ValueError, TypeError): rec[f] = 0
            else:
                rec[f] = str(val).strip()
        rec.setdefault("subject",""); rec.setdefault("grade",0)
        rec.setdefault("edition",""); rec.setdefault("unit","")
        rec.setdefault("knowledge",""); rec.setdefault("type","choice")
        rec.setdefault("difficulty",1); rec.setdefault("stem","")
        rec.setdefault("options",[]); rec.setdefault("answer","")
        rec.setdefault("explanation","")
        _type = normalize_question_type(rec.get("type"))
        if not _type:
            skipped_type += 1
            continue
        rec["type"] = _type
        if _type == "bool" and not rec.get("options"):
            rec["options"] = ["正确", "错误"]
        questions.append(rec)
    meta = None
    if "meta" in wb.sheetnames:
        try:
            mws = wb["meta"]; mrows = list(mws.iter_rows(values_only=True))
            if mrows and len(mrows[0]) >= 2 and str(mrows[0][0]).strip() == "键":
                meta = {}
                for r in mrows[1:]:
                    if r and r[0] is not None:
                        k = str(r[0]).strip(); v = r[1] if len(r) > 1 else ""
                        if isinstance(v, str):
                            s = v.strip()
                            if (s.startswith("{") and s.endswith("}")) or (s.startswith("[") and s.endswith("]")):
                                try: v = json.loads(s)
                                except Exception: pass
                        meta[k] = v
        except Exception: meta = None
    return questions, meta, skipped_blank, skipped_type


def normalize_imported_question(q: dict) -> dict:
    """把导入题目规范成题库统一字段。"""
    rec = {
        "id": str(q.get("id", "")).strip(),
        "subject": str(q.get("subject", "") or "").strip(),
        "grade": 0,
        "edition": str(q.get("edition", "") or "").strip(),
        "unit": str(q.get("unit", "") or "").strip(),
        "knowledge": str(q.get("knowledge", "") or "").strip(),
        "type": normalize_question_type(q.get("type")),
        "difficulty": 1,
        "stem": str(q.get("stem", "") or "").strip(),
        "options": [],
        "answer": str(q.get("answer", "") or "").strip(),
        "explanation": str(q.get("explanation", "") or "").strip(),
    }
    try: rec["grade"] = int(q.get("grade", 0) or 0)
    except (ValueError, TypeError): rec["grade"] = 0
    try: rec["difficulty"] = int(q.get("difficulty", 1) or 1)
    except (ValueError, TypeError): rec["difficulty"] = 1
    if rec["difficulty"] not in (1, 2, 3, 4, 5):
        rec["difficulty"] = 1
    opts = q.get("options") or []
    if isinstance(opts, list):
        rec["options"] = [str(o).strip() for o in opts if str(o).strip()]
    elif isinstance(opts, str):
        rec["options"] = [p.strip() for p in opts.split("|") if p.strip()]
    if rec["type"] == "bool" and not rec["options"]:
        rec["options"] = ["正确", "错误"]
    return rec


def parse_json_to_questions(raw: bytes):
    """解析 JSON 导入文件，支持对象或题目数组。"""
    try:
        data = json.loads(raw.decode("utf-8-sig"))
    except Exception as e:
        raise AdminError("IMPORT_JSON_PARSE_FAILED", "", detail=e)
    meta = None; subjects_hint = None
    if isinstance(data, list):
        raw_questions = data
    elif isinstance(data, dict):
        raw_questions = data.get("questions")
        if raw_questions is None: raise AdminError("IMPORT_JSON_MISSING", "")
        if isinstance(data.get("meta"), dict): meta = data["meta"]
        if isinstance(data.get("subjects"), list): subjects_hint = data["subjects"]
    else:
        raise AdminError("IMPORT_JSON_FORMAT", "")
    if not isinstance(raw_questions, list): raise AdminError("IMPORT_JSON_ARRAY", "")
    questions = []; skipped_blank = 0; skipped_type = 0
    for q in raw_questions:
        if not isinstance(q, dict): skipped_blank += 1; continue
        rec = normalize_imported_question(q)
        if not rec["type"]:
            skipped_type += 1
            continue
        questions.append(rec)
    return questions, meta, subjects_hint, skipped_blank, skipped_type

# ---------------- HTML（前半：CSS + 弹窗结构） ----------------
# 页面片段放 shared/partials/，server.py 只决定是否包含、填什么文本。
def _load_partial(name):
    """读取 shared/partials 片段；缺失时给出可操作的部署提示并退出。"""
    key = "partials/" + name
    path = _asset_path(key)
    try:
        return read_asset(key, path).decode("utf-8")
    except OSError:
        sys.stderr.write(
            "[SHARED_ASSETS_MISSING] 缺少 %s（期望路径：%s）。\n"
            "请把 shared/ 整目录同步到 server.py 同层（必须包含 partials/ 子目录），"
            "或改用单文件 server.py。\n" % (key, path))
        raise SystemExit(2)


ACCOUNT_ROW_HTML = _load_partial("account-row.html")
AUTH_WARNING_HTML = _load_partial("auth-warning.html")


def render_admin_page(title):
    """用共享模板渲染 NAS 管理页面。

    内置题库（App 内）由 BuiltinAdminPage.java 渲染：不需要账号入口、不显示
    默认密码横幅，它会自行把 {{ACCOUNT_ROW}} / {{AUTH_WARNING}} 替换为空。
    """
    template = read_asset("admin-page.html", ADMIN_PAGE_HTML).decode("utf-8")
    return (template
            .replace("{{TITLE}}", title)
            .replace("{{MODE}}", "online")
            .replace("{{ACCOUNT_ROW}}", ACCOUNT_ROW_HTML)
            .replace("{{BODY_CLASS}}", "admin-online")
            .replace("{{CSRF_META}}", ""))


ADMIN_HTML = render_admin_page(admin_msg("status", "PAGE_TITLE"))


# ---------------- HTTP 处理器 ----------------
def _next_question_id(bank: dict, subject: str, grade: int) -> str:
    """按学科前缀、年级生成下一个题目 ID。"""
    prefix = ""
    for s in bank.get("subjects", []):
        if s.get("name") == subject:
            prefix = str(s.get("prefix") or "")
            break
    if not prefix:
        prefix = re.sub(r"[^a-z0-9]", "", str(subject or "q").lower()) or "q"
        if not prefix[0].isalpha():
            prefix = "subj" + prefix
    head = prefix + "_g" + str(grade or 0) + "_q"
    pattern = re.compile(r"^" + re.escape(head) + r"(\d+)$")
    used = set()
    max_n = 0
    for q in bank.get("questions", []):
        qid = str(q.get("id", ""))
        used.add(qid)
        m = pattern.match(qid)
        if m:
            max_n = max(max_n, int(m.group(1)))
    n = max_n + 1
    while head + str(n) in used:
        n += 1
    return head + str(n)


def _question_issues(q: dict) -> list:
    """校验单题字段，返回 (错误码, 字段, 占位符参数) 列表。"""
    issues = []

    def too_long(name, value, limit):
        if len(str(value or "")) > limit:
            issues.append(("FIELD_TOO_LONG", name,
                           {"field": FIELD_LABELS.get(name, name), "limit": limit}))

    qid = str(q.get("id", "") or "").strip()
    if qid and not re.fullmatch(r"[a-z][a-z0-9_]*", qid):
        issues.append(("ID_INVALID", "id", {}))
    too_long("id", qid, MAX_LEN_ID)
    subject = str(q.get("subject", "") or "").strip()
    if not subject:
        issues.append(("SUBJECT_REQUIRED", "subject", {}))
    too_long("subject", subject, MAX_LEN_SUBJECT)
    stem = str(q.get("stem", "") or "").strip()
    if not stem:
        issues.append(("STEM_REQUIRED", "stem", {}))
    too_long("stem", stem, MAX_LEN_STEM)
    too_long("edition", q.get("edition"), MAX_LEN_EDITION)
    too_long("unit", q.get("unit"), MAX_LEN_UNIT)
    too_long("knowledge", q.get("knowledge"), MAX_LEN_KNOWLEDGE)
    too_long("explanation", q.get("explanation"), MAX_LEN_EXPLANATION)
    try:
        grade = int(q.get("grade", 0) or 0)
    except (TypeError, ValueError):
        grade = 0
    if grade < 1 or grade > 9:
        issues.append(("GRADE_INVALID", "grade", {}))
    qtype = normalize_question_type(q.get("type"))
    if not qtype:
        issues.append(("TYPE_UNSUPPORTED", "type",
                       {"type": str(q.get("type") or "").strip()}))
        return issues
    ans = str(q.get("answer", "") or "").strip()
    opts = [str(o).strip() for o in (q.get("options") or []) if str(o).strip()]
    if len(opts) > MAX_OPTIONS:
        issues.append(("FIELD_TOO_LONG", "options",
                       {"field": FIELD_LABELS["options"], "limit": MAX_OPTIONS}))
    for opt in opts:
        if len(opt) > MAX_LEN_OPTION:
            issues.append(("FIELD_TOO_LONG", "options",
                           {"field": FIELD_LABELS["options"], "limit": MAX_LEN_OPTION}))
            break
    if qtype == "bool":
        if ans not in ("正确", "错误"):
            issues.append(("BOOL_ANSWER_INVALID", "answer", {}))
    elif qtype in ("choice", "", "None"):
        if len(opts) < 2:
            issues.append(("CHOICE_OPTIONS_MIN", "options", {}))
        elif not ans:
            issues.append(("ANSWER_REQUIRED", "answer", {}))
        elif ans not in opts:
            issues.append(("ANSWER_NOT_IN_OPTIONS", "answer", {"answer": ans}))
    return issues

class H(BaseHTTPRequestHandler):
    # 管理页一次加载要拉十几个静态资源：HTTP/1.1 允许 keep-alive（所有响应都带 Content-Length）
    protocol_version = "HTTP/1.1"
    """题库后台 HTTP 处理器。"""
    # keep-alive 空闲连接会占 worker；默认 10 秒释放，可用环境变量覆盖（R-07）。
    timeout = int(os.environ.get("KIDSLOCK_HTTP_TIMEOUT", "10"))

    def log_message(self, fmt, *args):
        # 访问日志：路径里的 query 可能带 token，统一打码；401/403/413/500 也能留下痕迹（复审 R-25）
        try:
            line = fmt % args
            line = re.sub(r"(\S+?)\?[^\s\"]+", r"\1?…", line)
            sys.stderr.write("[ACCESS] %s %s\n" % (self.address_string(), line))
        except Exception:
            pass

    def handle(self):
        """连接数超过上限时直接回 503，不再创建线程/占用 fd（复审 N-42）。"""
        global ACTIVE_CONNECTIONS
        with ACTIVE_LOCK:
            if ACTIVE_CONNECTIONS >= MAX_ACTIVE_CONNECTIONS:
                overloaded = True
            else:
                ACTIVE_CONNECTIONS += 1
                overloaded = False
        if overloaded:
            self.close_connection = True
            try:
                body = ('{"ok":false,"code":"SERVER_BUSY","error":"%s"}'
                        % admin_msg("errors", "SERVER_BUSY")).encode("utf-8")
                self.wfile.write(
                    ("HTTP/1.1 503 Service Unavailable\r\n"
                     "Content-Type: application/json; charset=utf-8\r\n"
                     "Content-Length: %d\r\nConnection: close\r\n\r\n"
                     % len(body)).encode("latin-1") + body)
                self.wfile.flush()
            except Exception:
                pass
            return
        try:
            super().handle()
        finally:
            with ACTIVE_LOCK:
                ACTIVE_CONNECTIONS -= 1

    def parse_request(self):
        if len(getattr(self, "raw_requestline", b"")) > MAX_REQUEST_LINE_BYTES:
            self._reject_header()
            return False
        original = self.rfile
        self.rfile = LimitedHeaderReader(
            original, MAX_HEADER_LINE_BYTES, MAX_HEADER_BYTES, MAX_HEADER_COUNT)
        try:
            return super().parse_request()
        except HeaderTooLarge:
            self._reject_header()
            return False
        finally:
            self.rfile = original

    def _reject_header(self):
        self.close_connection = True
        try:
            if getattr(self, "path", "").startswith("/api/"):
                self._send_json(431, {"ok": False, "code": "HEADERS_TOO_LARGE",
                                      "error": admin_msg("errors", "HEADERS_TOO_LARGE")})
            else:
                self.send_error(431, "Request Header Fields Too Large")
        except Exception:
            pass

    def _drain_body(self, limit):
        """有上限地读掉请求体，避免响应前直接关连接导致客户端收到 RST。"""
        try:
            remaining = max(0, int(limit))
            while remaining > 0:
                chunk = self.rfile.read(min(65536, remaining))
                if not chunk:
                    break
                remaining -= len(chunk)
        except Exception:
            pass

    def _read_body(self, max_bytes):
        raw_len = self.headers.get("Content-Length")
        if raw_len is None:
            raise BodyError(411, "LENGTH_REQUIRED", admin_msg("errors", "LENGTH_REQUIRED"))
        try:
            n = int(raw_len)
        except Exception:
            raise BodyError(400, "BAD_CONTENT_LENGTH", admin_msg("errors", "BAD_CONTENT_LENGTH"))
        if n < 0:
            raise BodyError(400, "BAD_CONTENT_LENGTH", admin_msg("errors", "BAD_CONTENT_LENGTH"))
        if n > max_bytes:
            self._drain_body(min(n, max_bytes + 1024 * 1024))
            raise BodyError(413, "PAYLOAD_TOO_LARGE",
                            admin_msg("errors", "PAYLOAD_TOO_LARGE", limit=_human_bytes(max_bytes)))
        if n == 0:
            return b""
        data = self.rfile.read(n)
        if len(data) != n:
            raise BodyError(400, "BAD_CONTENT_LENGTH", admin_msg("errors", "BAD_CONTENT_LENGTH"))
        return data

    def _error_code(self, status, msg):
        """按 HTTP 状态补齐前端错误码；业务错误应自带 code。"""
        path = urlparse(self.path).path
        if status == 401: return "UNAUTHORIZED"
        if status == 404: return "NOT_FOUND"
        if status == 501: return "FEATURE_UNAVAILABLE"
        if path == "/api/subjects": return "SUBJECT_ERROR"
        if path == "/api/mastery/reset": return "MASTERY_ERROR"
        if path.startswith("/api/import"): return "IMPORT_FAILED"
        if path.endswith((".js", ".css")): return "STATIC_ERROR"
        return "API_ERROR"

    def _head_only(self):
        return bool(getattr(self, "_head_request", False))

    def _write_body(self, body):
        # HEAD 复用 GET 的响应头，但不写响应体（复审 R-08）
        if not self._head_only():
            self.wfile.write(body)

    def _send_json(self, code, obj):
        """发送 JSON 响应；错误响应统一补齐 ok/code/field/error。"""
        if isinstance(obj, dict) and (code >= 400 or obj.get("ok") is False):
            obj = dict(obj)
            obj["ok"] = False
            text = obj.get("error")
            text = "" if text is None else str(text)
            obj["code"] = str(obj.get("code") or self._error_code(code, text))
            obj["field"] = str(obj.get("field") or "")
            if not text:
                text = localized_error(obj["code"])
            obj["error"] = text
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        # API 响应即用即关，避免空闲 keep-alive 一直占 worker；静态资源仍保持连接复用。
        self.send_header("Connection", "close")
        self.close_connection = True
        self.end_headers(); self._write_body(body)

    _DEVICE_ERROR_STATUS = {
        "REFRESH_IP_DENIED": 403,
        "REFRESH_UNSUPPORTED": 501,
    }

    def _send_devices_error(self, exc, default_code):
        """设备接口错误：业务异常保留自己的 code，其余归入默认 code。"""
        code = getattr(exc, "code", "") or default_code
        text = str(exc) if getattr(exc, "code", "") else devices_msg("errors", default_code, detail=exc)
        status = self._DEVICE_ERROR_STATUS.get(code, 400)
        return self._send_json(status, {"ok": False, "code": code, "error": text})

    def _send_tv_json(self, code, obj):
        """TV API 兼容发送：保持旧响应结构，不做 admin 错误字段补全。"""
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers(); self._write_body(body)

    def _send_html(self, code, html: str):
        """发送 HTML 响应。"""
        body = html.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers(); self._write_body(body)

    def _send_binary(self, code, body: bytes, content_type: str, filename: str = None):
        """发送二进制响应，可选附件文件名。"""
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        if filename:
            self.send_header("Content-Disposition", f'attachment; filename="{filename}"')
        self.end_headers(); self._write_body(body)


    # ==================== 管理认证 ====================

    def _cookie_token(self):
        cookie = self.headers.get("Cookie", "") or ""
        for part in cookie.split(";"):
            item = part.strip()
            if item.startswith("KIDLOCK_ADMIN="):
                return item[len("KIDLOCK_ADMIN="):].strip()
        return ""

    def _session(self):
        token = self._cookie_token()
        return token if _session_valid(token) else None

    def _same_origin(self):
        """同源校验：Origin/Referer 的主机名 **和端口** 都要和 Host 一致。

        没有 Origin/Referer 时退而看 Sec-Fetch-Site：明确 cross-site 的拒绝，
        same-origin / none（地址栏直接访问）放行（复审 N-38）。
        """
        origin = self.headers.get("Origin", "") or self.headers.get("Referer", "")
        if not origin:
            site = (self.headers.get("Sec-Fetch-Site", "") or "").lower()
            return site in ("", "same-origin", "none")
        parsed = urlparse(origin)
        host = (parsed.hostname or "").lower()
        if not host:
            return False
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
        header_host, expected_port = _split_host_port(
            self.headers.get("Host", "") or "", getattr(self.server, "server_port", 80))
        if not header_host:
            return False
        return host == header_host and port == expected_port

    def _send_login_page(self, error=""):
        html = read_asset("login.html", LOGIN_HTML).decode("utf-8")
        error_text = error or ""
        html = (html
                .replace("{{ERROR_TEXT}}", _html_escape(error_text))
                .replace("{{ERROR_HIDDEN}}", "" if error_text else " hidden"))
        self._send_html(200, html)

    def _send_password_page(self):
        html = read_asset("password.html", PASSWORD_HTML).decode("utf-8")
        self._send_html(200, html)

    def _redirect(self, location, extra_headers=None):
        self.send_response(302)
        self.send_header("Location", location)
        self.send_header("Content-Length", "0")
        for name, value in (extra_headers or []):
            self.send_header(name, value)
        self.end_headers()

    def _handle_login(self):
        raw = self._read_body(4096)
        form = {k: v[0] for k, v in parse_qs(
            raw.decode("utf-8", "replace")).items()}
        password = str(form.get("password") or "")
        ip = self.client_address[0] if self.client_address else "unknown"
        # 查锁 → 校验 → 计数放进同一个临界区，避免并发放大尝试次数（复审 N-19）
        with LOGIN_LOCK:
            locked = _login_locked_unlocked(ip)
            if locked > 0:
                remaining = locked
                ok = None
            else:
                remaining = 0
                ok = _verify_admin_password(password)
                if not ok:
                    _record_login_failure_unlocked(ip)
                else:
                    _reset_login_failures_unlocked(ip)
        if remaining > 0:
            _audit_write("login_failed", admin={"session": "", "ip": ip},
                         result="failed", code="LOGIN_LOCKED")
            return self._send_login_page(
                admin_msg("errors", "LOGIN_LOCKED",
                          sec=max(1, (remaining + 999) // 1000)))
        if not ok:
            _audit_write("login_failed", admin={"session": "", "ip": ip},
                         result="failed", code="PASSWORD_WRONG")
            return self._send_login_page(admin_msg("errors", "PASSWORD_WRONG"))
        token = _create_session()
        _audit_write("login_success",
                     admin={"session": _audit_session_hash(token), "ip": ip},
                     result="ok")
        cookie = ("KIDLOCK_ADMIN=%s; Path=/; HttpOnly; "
                  "SameSite=Strict; Max-Age=43200") % token
        self._redirect("/devices", [("Set-Cookie", cookie)])

    def _handle_password_change(self):
        raw = self._read_body(4096)
        try:
            payload = json.loads(raw.decode("utf-8") or "{}")
        except Exception:
            return self._send_json(400, {"ok": False, "code": "BAD_JSON",
                                        "error": admin_msg("errors", "BAD_JSON", detail="invalid")})
        current = str(payload.get("current") or "")
        new_password = str(payload.get("new_password") or "")
        confirm = str(payload.get("confirm") or "")
        if not _verify_admin_password(current):
            return self._send_json(400, {"ok": False, "code": "PASSWORD_WRONG",
                                        "error": admin_msg("errors", "PASSWORD_WRONG")})
        if len(new_password) < ADMIN_PASSWORD_MIN:
            return self._send_json(400, {"ok": False, "code": "PASSWORD_TOO_SHORT",
                                        "error": admin_msg("errors", "PASSWORD_TOO_SHORT",
                                                           min=ADMIN_PASSWORD_MIN)})
        if new_password != confirm:
            return self._send_json(400, {"ok": False, "code": "PASSWORD_MISMATCH",
                                        "error": admin_msg("errors", "PASSWORD_MISMATCH")})
        with AUTH_LOCK:
            version = int(AUTH.get("auth_version") or 1)
        _write_admin_auth(new_password, False, version + 1)
        _clear_all_sessions()
        _audit_write("admin_post",
                     admin={"session": _audit_session_hash(self._cookie_token()),
                            "ip": self.client_address[0] if self.client_address else ""},
                     path="/api/password", result="ok")
        return self._send_json(200, {"ok": True})

    def _auth_gate_get(self, p):
        if p == "/login":
            self._send_login_page()
            return True
        if p == "/logout":
            token = self._cookie_token()
            _audit_write("logout",
                         admin={"session": _audit_session_hash(token),
                                "ip": self.client_address[0] if self.client_address else ""},
                         result="ok")
            _drop_session(token)
            cookie = ("KIDLOCK_ADMIN=; Path=/; HttpOnly; "
                      "SameSite=Strict; Max-Age=0")
            self._redirect("/login", [("Set-Cookie", cookie)])
            return True
        if p == "/password":
            if not self._session():
                self._redirect("/login")
            else:
                self._send_password_page()
            return True
        if p in ("/api/next", "/api/availability"):
            return False
        if p in ASSET_FILES:
            return False
        if p == "/":
            location = "/devices" if self._session() else "/login"
            self._redirect(location)
            return True
        is_api = p.startswith("/api/")
        is_page = p in ("/online-qbank", "/devices", "/devices/")
        if is_api or is_page:
            if not self._session():
                if is_api:
                    self._send_json(401, {"ok": False, "code": "UNAUTHORIZED",
                                         "error": admin_msg("errors", "UNAUTHORIZED")})
                else:
                    self._redirect("/login")
                return True
        return False

    def _auth_gate_post(self, p):
        if p == "/login":
            self._handle_login()
            return True
        if p == "/logout":
            _drop_session(self._cookie_token())
            self._redirect("/login")
            return True
        if p in ("/api/device/heartbeat", "/api/submit", "/api/question-review"):
            return False
        if not self._session():
            self._send_json(401, {"ok": False, "code": "UNAUTHORIZED",
                                 "error": admin_msg("errors", "UNAUTHORIZED")})
            return True
        if not self._same_origin():
            self._send_json(403, {"ok": False, "code": "CSRF",
                                 "error": admin_msg("errors", "UNAUTHORIZED")})
            return True
        if _must_change_password() and p != "/api/admin/password":
            self._send_json(403, {"ok": False, "code": "PASSWORD_CHANGE_REQUIRED",
                                 "error": admin_msg("errors", "PASSWORD_CHANGE_REQUIRED")})
            return True
        if p == "/api/admin/password":
            self._handle_password_change()
            return True
        return False

    def _with_auth_warning(self, html):
        banner = ""
        if _must_change_password():
            banner = AUTH_WARNING_HTML.replace(
                "{{WARNING_TEXT}}",
                _html_escape(admin_msg("status", "DEFAULT_PASSWORD_WARNING")))
        return html.replace("{{AUTH_WARNING}}", banner)

    def do_GET(self):
        """处理管理页面、静态资源、题库查询和导出。"""
        try:
            self._do_get()
        except (BrokenPipeError, ConnectionResetError):
            pass
        except BodyError as e:
            self.close_connection = True
            try:
                self._send_json(e.status, {"ok": False, "code": e.code, "error": e.message})
            except Exception:
                pass
        except Exception as e:
            # 未捕获异常也要给客户端一个可读的中文 500，不能只断连（复审 N-07）
            self.close_connection = True
            try:
                self._send_json(500, {"ok": False, "code": "INTERNAL_ERROR",
                                      "error": admin_msg("errors", "GENERIC_ERROR")})
            except Exception:
                pass
            self._log_internal_error(e)

    def _log_internal_error(self, exc):
        import traceback
        try:
            sys.stderr.write("[INTERNAL_ERROR] %s\n" % self.path)
            traceback.print_exception(type(exc), exc, exc.__traceback__, file=sys.stderr)
        except Exception:
            pass

    def _do_get(self):
        u = urlparse(self.path); p = u.path
        if p.startswith("/updates/"):
            name = p[len("/updates/"):]
            if re.fullmatch(r"[0-9a-f]{64}\.apk", name):
                path = os.path.join(UPDATES_DIR, name)
                if os.path.isfile(path):
                    with open(path, "rb") as f:
                        data = f.read()
                    self._send_binary(200, data,
                                      "application/vnd.android.package-archive")
                    _note_download(name[:-4], self.client_address[0])
                    return
            return self._send_json(404, {"ok": False, "code": "NOT_FOUND"})
        if self._auth_gate_get(p):
            return
        asset = ASSET_FILES.get(p)
        if asset:
            name, path, content_type = asset
            try:
                data = read_asset(name, path)
            except Exception as e:
                # 细节只进服务端日志，浏览器只看到分类文案（复审 R-26）
                sys.stderr.write("[READ_ASSET_FAILED] %s: %r\n" % (name, e))
                return self._send_json(500, {"ok": False, "error": admin_msg("errors", "READ_ASSET_FAILED", detail="")})
            return self._send_binary(200, data, content_type)
        if p in ("/", ""):
            self.send_response(302)
            self.send_header("Location", "/devices")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if p == "/online-qbank":
            return self._send_html(200, self._with_auth_warning(ADMIN_HTML))
        if p in ("/devices", "/devices/"):
            try:
                return self._send_html(200, self._with_auth_warning(
                    read_asset("devices-page.html", DEVICES_PAGE).decode("utf-8")))
            except Exception as e:
                return self._send_json(500, {"ok": False, "code": "PAGE_LOAD_FAILED",
                                            "error": devices_msg("errors", "PAGE_LOAD_FAILED", detail=e)})
        if p == "/api/admin/audit":
            q = parse_qs(u.query)
            event = (q.get("type") or [""])[0]
            limit = (q.get("limit") or ["200"])[0]
            return self._send_json(200, {"ok": True, "events": _audit_read(event, limit)})
        if p == "/audit":
            return self._send_html(200, self._with_auth_warning(
                read_asset("audit-page.html", AUDIT_PAGE_HTML).decode("utf-8")))
        if p == "/api/devices":
            return self._send_json(200, devices_payload())
        if p == "/api/device-updates":
            return self._send_json(200, {"ok": True, "files": list_updates()})
        m = re.fullmatch(r"/api/device-updates/adb/([0-9a-f]{64})/log", p)
        if m:
            path = _adb_fail_log_path(m.group(1))
            if not os.path.isfile(path):
                return self._send_json(404, {"ok": False, "code": "LOG_NOT_FOUND",
                                              "error": devices_msg("errors", "LOG_NOT_FOUND")})
            with open(path, "r", encoding="utf-8") as f:
                data = f.read().encode("utf-8")
            return self._send_binary(200, data, "text/plain; charset=utf-8")
        if p == "/api/devices/upgrade":
            key = (parse_qs(u.query).get("key") or [""])[0]
            with DEVICES_LOCK:
                rec = DEVICES.get(key)
                task = dict(rec.get("update") or {}) if rec else None
            if not task:
                return self._send_json(200, {"ok": True, "update": None})
            _expire_update(task)
            return self._send_json(200, {"ok": True, "update": _update_view(task)})
        if p == "/api/devices/port":
            return self._send_json(405, {"ok": False, "code": "METHOD_NOT_ALLOWED",
                                        "error": devices_msg("errors", "METHOD_NOT_ALLOWED")})
        if p == "/api/admin/bootstrap":
            with BANK_LOCK:
                bank = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
            return self._send_json(200, {
                "ok": True,
                "mode": "online",
                "title": admin_msg("status", "PAGE_TITLE"),
                "version": VERSION,
                "headerIcon": "fa-pen-to-square",
                "headerIconColor": "#1d6f9c",
                "subtitle": admin_msg("status", "PAGE_SUBTITLE"),
                "subtitleIcon": "fa-database",
                "footerNote": "",
                "path": os.path.basename(BANK),
                "bank": bank,
                "meta": {},
                "features": {
                    "mastery": True,
                    "excel": HAS_OPENPYXL,
                    "restore": True,
                    "reset": False,
                    "appEligible": False,
                    "backToWeb": False,
                    "backToDevices": True,
                    "autoId": False,
                    "importMenu": True
                }
            })

        if p == "/api/questions":
            with BANK_LOCK:
                snapshot = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
            return self._send_json(200, {"ok": True, "path": os.path.basename(BANK),
                                         "data": snapshot})
        if p == "/api/subjects":
            with BANK_LOCK:
                subjects = json.loads(json.dumps(BANK_DATA.get("subjects", []), ensure_ascii=False))
                counts = {}
                for q in QUESTIONS:
                    s = q.get("subject", ""); counts[s] = counts.get(s, 0) + 1
            for s in subjects:
                s["count"] = counts.get(s.get("name", ""), 0)
            return self._send_json(200, {"ok": True, "subjects": subjects})
        if p == "/api/mastery":
            with MASTERY_LOCK:
                snapshot = json.loads(json.dumps(mastery, ensure_ascii=False))
            with BANK_LOCK:
                all_knowledge = sorted({q.get("knowledge", "") for q in QUESTIONS if q.get("knowledge")})
            stats = snapshot.pop("_stats", {})
            return self._send_json(200, {"ok": True, "mastery": snapshot,
                                         "stats": stats, "today": today_str(),
                                         "all_knowledge": all_knowledge,
                                         "path": os.path.basename(MASTERY_FILE)})

        if p == "/api/export.xlsx":
            if not HAS_OPENPYXL:
                return self._send_json(500, {"ok": False, "error": admin_msg("errors", "OPENPYXL_MISSING")})
            try:
                with BANK_LOCK:
                    snapshot = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
                blob = export_questions_to_xlsx(snapshot)
            except Exception as e:
                return self._send_json(500, {"ok": False, "code": "EXPORT_FAILED",
                                            "error": admin_msg("errors", "EXPORT_FAILED", detail=e)})
            return self._send_binary(200, blob,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "questions.xlsx")

        if p == "/api/export.json":
            with BANK_LOCK:
                snapshot = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
            blob = json.dumps(snapshot, ensure_ascii=False, indent=2).encode("utf-8")
            return self._send_binary(200, blob, "application/json; charset=utf-8", "questions.json")

        if p == "/api/availability":
            q = parse_qs(u.query)
            def _first(name, default=""):
                vals = q.get(name)
                return vals[0] if vals else default
            try:
                grade = int(_first("grade", "0"))
            except ValueError:
                return self._send_tv_json(400, {"error": admin_msg("errors", "BAD_PARAMS")})
            subjects = []
            seen = set()
            for key in ("subjects", "subject"):
                for raw in q.get(key, []):
                    for s in raw.split(","):
                        s = s.strip()
                        if s and s not in seen:
                            seen.add(s); subjects.append(s)
            edition_raw = _first("edition", "")
            edition_match = _first("edition_match", "")
            exclude_pending = _first("exclude_pending", "").strip().lower() in ("1", "true", "yes")
            editions = ([e.strip() for e in edition_raw.split(",")]
                        if subjects and edition_raw else [])
            with BANK_LOCK:
                snapshot = list(QUESTIONS)
            if not subjects:
                subjects = sorted({x.get("subject", "") for x in snapshot
                                   if x.get("grade") == grade and x.get("subject")})
            subject_index = {s: i for i, s in enumerate(subjects)}
            out = []
            for subject in subjects:
                base = [x for x in snapshot
                        if x.get("grade") == grade and x.get("subject") == subject]
                if exclude_pending:
                    base = [x for x in base if not _flag_on(x.get("review_pending"))]
                if editions:
                    if len(editions) == 1:
                        expected = editions[0]
                    else:
                        i = subject_index.get(subject, -1)
                        expected = editions[i] if 0 <= i < len(editions) else ""
                    if expected:
                        if edition_match == "prefix":
                            strict = [x for x in base
                                      if (x.get("edition", "") or "").startswith(expected)]
                        else:
                            strict = [x for x in base if x.get("edition", "") == expected]
                    else:
                        strict = list(base)
                else:
                    strict = list(base)
                out.append({"subject": subject,
                            "strict": len(strict), "any": len(base)})
            return self._send_tv_json(200, {"subjects": out})

        if p == "/api/next":
            q = parse_qs(u.query)
            def _first(name, default=""):
                vals = q.get(name)
                return vals[0] if vals else default
            try:
                child = _first("child_id", "")
                count = max(1, min(MAX_NEXT_COUNT, int(_first("count", "3"))))
                grade = int(_first("grade", "0"))
                edition_raw = _first("edition", "")
                edition_match = _first("edition_match", "")
            except ValueError:
                return self._send_tv_json(400, {"error": admin_msg("errors", "BAD_PARAMS")})
            try:
                touch_fetch_device(child, self.client_address[0])
            except Exception:
                pass
            subjects = []
            seen_subjects = set()
            for key in ("subjects", "subject"):
                for raw in q.get(key, []):
                    for item in raw.split(","):
                        item = item.strip()
                        if item and item not in seen_subjects:
                            seen_subjects.add(item)
                            subjects.append(item)
            # D-42：exclude_pending 缺省=不过滤（旧客户端行为不变）
            exclude_pending = _first("exclude_pending", "").strip().lower() in ("1", "true", "yes")
            pending_fallback = False
            with BANK_LOCK:
                snapshot = list(QUESTIONS)
                base = [x for x in snapshot if x.get("grade") == grade]
                if subjects:
                    subject_set = set(subjects)
                    base = [x for x in base if x.get("subject") in subject_set]
                if exclude_pending:
                    kept = [x for x in base if not _flag_on(x.get("review_pending"))]
                    if len(kept) >= count:
                        base = kept
                    else:
                        # 排除后不够一轮：回退为包含待复核题，避免锁屏无题可用
                        pending_fallback = True
                editions = [e.strip() for e in edition_raw.split(",")] if edition_raw else []
                if editions:
                    subject_index = {name: i for i, name in enumerate(subjects)}
                    def _edition_for(subject):
                        if len(editions) == 1:
                            return editions[0]
                        i = subject_index.get(subject, -1)
                        return editions[i] if 0 <= i < len(editions) else ""
                    def _edition_matches(actual, expected):
                        if not expected:
                            return True
                        if edition_match == "prefix":
                            return (actual or "").startswith(expected)
                        return (actual or "") == expected
                    strict = [x for x in base
                              if _edition_matches(x.get("edition", ""),
                                                  _edition_for(x.get("subject", "")))]
                elif edition_raw:
                    if edition_match == "prefix":
                        strict = [x for x in base
                                  if (x.get("edition", "") or "").startswith(edition_raw)]
                    else:
                        strict = [x for x in base if x.get("edition", edition_raw) == edition_raw]
                else:
                    strict = list(base)
                # 版本回退：严格版本不足时补同年级同学科的任意版本
                relaxed = list(base)
                edition_fallback = False
                if len(strict) < count:
                    strict_ids = {id(x) for x in strict}
                    strict = strict + [x for x in relaxed if id(x) not in strict_ids]
                    edition_fallback = True
                pool = strict
            if not pool:
                return self._send_tv_json(200, {"questions": []})
            with MASTERY_LOCK:
                m = dict(mastery.get(child, {}) or {})

            def qid(item):
                return str(item.get("id") or "").strip() or (
                    str(item.get("subject") or "") + "|" + str(item.get("stem") or ""))

            def weight(item, round_no, recent, knowledge_last):
                mastery_value = m.get(item.get("knowledge", ""), 0.5)
                value = max(0.05, 1.0 - mastery_value)
                last = recent.get(qid(item))
                if last:
                    delta = round_no - int(last)
                    if delta <= 1:
                        value *= 0.15
                    elif delta == 2:
                        value *= 0.4
                    elif delta == 3:
                        value *= 0.7
                knowledge = str(item.get("knowledge") or "")
                last_k = knowledge_last.get(knowledge)
                if knowledge and last_k and round_no - int(last_k) <= 1:
                    value *= 0.3
                return value

            def pick(candidates, round_no, recent, knowledge_last):
                if not candidates:
                    return None
                weights = [weight(x, round_no, recent, knowledge_last) for x in candidates]
                total = sum(weights)
                if total <= 0:
                    return random.choice(candidates)
                r = random.random() * total
                for item, w in zip(candidates, weights):
                    r -= w
                    if r <= 0:
                        return item
                return candidates[-1]

            with SELECTION_LOCK:
                st = selection.setdefault(child, {}) if child else {}
                round_no = int(st.get("round_seq", 0)) + 1
                recent_list = st.get("recent") or []
                recent = {}
                for item in recent_list:
                    if isinstance(item, dict) and item.get("id"):
                        recent[str(item.get("id"))] = int(item.get("round", 0))
                knowledge_last = dict(st.get("knowledge_last_round") or {})
                picked = []
                picked_ids = set()
                # 每个学科先选 1 题
                for subject in subjects:
                    if len(picked) >= count:
                        break
                    candidates = [x for x in pool
                                  if x.get("subject") == subject and qid(x) not in picked_ids]
                    chosen = pick(candidates, round_no, recent, knowledge_last)
                    if chosen is not None:
                        picked.append(chosen)
                        picked_ids.add(qid(chosen))
                # 剩余名额按权重补足
                while len(picked) < count:
                    candidates = [x for x in pool if qid(x) not in picked_ids]
                    chosen = pick(candidates, round_no, recent, knowledge_last)
                    if chosen is None:
                        break
                    picked.append(chosen)
                    picked_ids.add(qid(chosen))
                if child:
                    st["round_seq"] = round_no
                    for item in picked:
                        recent_list.append({
                            "id": qid(item),
                            "knowledge": str(item.get("knowledge") or ""),
                            "round": round_no,
                        })
                        knowledge = str(item.get("knowledge") or "")
                        if knowledge:
                            knowledge_last[knowledge] = round_no
                    # 只保留最近 100 条
                    recent_list = recent_list[-100:]
                    st["recent"] = recent_list
                    st["knowledge_last_round"] = knowledge_last
                    selection[child] = st
                    _save_selection_unlocked()
            result = [_shuffle_options_for_output(x) for x in picked]
            return self._send_tv_json(200, {
                "questions": result,
                "edition_fallback": edition_fallback,
                "pending_fallback": pending_fallback,
            })
        return self._send_json(404, {"error": admin_msg("errors", "NOT_FOUND")})

    def _merge_imported(self, imported, meta, subjects_hint, update_existing):
        """把导入题目合并进题库，支持按 ID 更新（读改写在同一临界区）。"""
        def mutate(new_data):
            used_prefixes = {s.get("prefix") for s in new_data["subjects"] if s.get("prefix")}
            if subjects_hint:
                for s in subjects_hint:
                    if not isinstance(s, dict): continue
                    name = str(s.get("name", "") or "").strip()
                    pfx = str(s.get("prefix", "") or "").strip().lower()
                    if not name: continue
                    if any(x.get("name") == name for x in new_data["subjects"]): continue
                    if not pfx or not re.fullmatch(r'[a-z][a-z0-9_]*', pfx) or pfx in used_prefixes:
                        pfx = _normalize_subject_prefix(name, used_prefixes)
                    else:
                        used_prefixes.add(pfx)
                    new_data["subjects"].append({"name": name, "prefix": pfx})
            # 先逐条校验：学科/题干必填、题型与答案必须自洽，不合规的直接跳过并计数（复审 N-16）
            valid = []
            skipped_invalid = 0
            skipped_options_high = 0
            skipped_options_low = 0
            for q in imported:
                subj = str(q.get("subject", "") or "").strip()
                stem = str(q.get("stem", "") or "").strip()
                qtype = normalize_question_type(q.get("type"))
                if not subj or not stem:
                    skipped_invalid += 1
                    continue
                if qtype != "bool":
                    opts = [str(o).strip() for o in (q.get("options") or [])
                            if str(o).strip()]
                    if len(opts) < 2:
                        skipped_options_low += 1
                        skipped_invalid += 1
                        continue
                    if len(opts) > MAX_OPTIONS:
                        skipped_options_high += 1
                        skipped_invalid += 1
                        continue
                if _question_issues(q):
                    skipped_invalid += 1
                    continue
                valid.append(q)
            imported_valid = valid
            for q in imported_valid:
                subj = q.get("subject", "")
                if subj and not any(s.get("name") == subj for s in new_data["subjects"]):
                    pfx = _normalize_subject_prefix(subj, used_prefixes)
                    new_data["subjects"].append({"name": subj, "prefix": pfx})
            prefix_map = {s["name"]: s["prefix"] for s in new_data["subjects"] if s.get("name") and s.get("prefix")}

            max_seq = {}
            seq_re = re.compile(r'^(.+_g\d+_)q(\d+)$')
            for q in new_data["questions"]:
                m = seq_re.match(str(q.get("id", "")))
                if m:
                    key = m.group(1); n = int(m.group(2))
                    if n > max_seq.get(key, 0): max_seq[key] = n

            existing_map = {q.get("id"): i for i, q in enumerate(new_data["questions"])}
            used_ids = set(existing_map.keys())
            existing_keys = set(_import_dup_key(q) for q in new_data["questions"])
            file_keys = set()

            added = 0; updated = 0; skipped_dup = 0

            for q in imported_valid:
                qid = q.get("id", "")
                if update_existing and qid and qid in existing_map:
                    k = _import_dup_key(q)
                    old_k = _import_dup_key(new_data["questions"][existing_map[qid]])
                    other_keys = existing_keys - {old_k}
                    if k in other_keys or k in file_keys:
                        skipped_dup += 1; continue
                    _carry_review_fields(q, new_data["questions"][existing_map[qid]])
                    new_data["questions"][existing_map[qid]] = q
                    existing_keys.discard(old_k); existing_keys.add(k)
                    file_keys.add(k); updated += 1
                    continue

                k = _import_dup_key(q)
                if k in existing_keys or k in file_keys:
                    skipped_dup += 1; continue

                subj = q.get("subject", "")
                grade = q.get("grade", 0) or 0
                pfx = prefix_map.get(subj)
                if not pfx:
                    pfx = _normalize_subject_prefix(subj or 'subj', used_prefixes)
                    new_data["subjects"].append({"name": subj or pfx, "prefix": pfx})
                    prefix_map[subj or pfx] = pfx
                key = f"{pfx}_g{grade}_"
                n = max_seq.get(key, 0) + 1
                new_id = f"{key}q{n}"
                while new_id in used_ids:
                    n += 1; new_id = f"{key}q{n}"
                max_seq[key] = n; used_ids.add(new_id)

                q2 = dict(q); q2["id"] = new_id
                new_data["questions"].append(q2)
                existing_keys.add(k); file_keys.add(k); added += 1

            if meta is not None:
                old_meta = new_data.get("meta") or {}
                if not isinstance(old_meta, dict): old_meta = {}
                old_meta.update(meta); new_data["meta"] = old_meta
            elif not new_data.get("meta"):
                new_data["meta"] = {}

            result = {"ok": True, "added": added, "updated": updated,
                      "skipped_dup": skipped_dup, "skipped_invalid": skipped_invalid,
                      "skipped_options_high": skipped_options_high,
                      "skipped_options_low": skipped_options_low,
                      "count": len(new_data["questions"])}
            # 没有实际改动就不写盘，避免无谓的备份与 fsync
            return result, (added > 0 or updated > 0)

        return _mutate_bank(mutate)

    def do_HEAD(self):
        """HEAD：复用 GET 路由，只发响应头。"""
        self._head_request = True
        try:
            self._do_get()
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as e:
            self._log_internal_error(e)
            try:
                self.send_response(500)
                self.send_header("Content-Length", "0")
                self.end_headers()
            except Exception:
                pass
        finally:
            self._head_request = False

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Allow", "GET, HEAD, POST, OPTIONS")
        self.send_header("Content-Length", "0")
        self.end_headers()

    def _method_not_allowed(self):
        self.send_response(405)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Allow", "GET, HEAD, POST, OPTIONS")
        body = json.dumps({"ok": False, "code": "METHOD_NOT_ALLOWED",
                           "error": admin_msg("errors", "METHOD_NOT_ALLOWED")},
                          ensure_ascii=False).encode("utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self._write_body(body)

    do_PUT = _method_not_allowed
    do_DELETE = _method_not_allowed
    do_PATCH = _method_not_allowed

    def do_POST(self):
        try:
            p = urlparse(self.path).path
            if self._auth_gate_post(p):
                return
            self._do_post()
        except BodyError as e:
            self.close_connection = True
            try:
                self._send_json(e.status, {"ok": False, "code": e.code, "error": e.message})
            except Exception:
                pass
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as e:
            self.close_connection = True
            try:
                self._send_json(500, {"ok": False, "code": "INTERNAL_ERROR",
                                      "error": admin_msg("errors", "GENERIC_ERROR")})
            except Exception:
                pass
            self._log_internal_error(e)

    def _do_post(self):
        """处理单题保存/删除、导入、学科和掌握度写入。"""
        u = urlparse(self.path); p = u.path

        if p == "/api/device/heartbeat":
            raw = self._read_body(MAX_BODY_DEVICE)
            if not raw:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": devices_msg("errors", "BAD_JSON", detail="empty")})
            try:
                record = record_heartbeat(json.loads(raw.decode("utf-8") or "{}"), self.client_address[0])
                update = _take_pending_update(record)
                if update:
                    with DEVICES_LOCK:
                        _save_devices_unlocked()
            except Exception as e:
                return self._send_devices_error(e, "HEARTBEAT_INVALID")
            payload = {"ok": True}
            if update:
                payload["update"] = update
            return self._send_json(200, payload)

        m = re.fullmatch(r"/api/devices/([^/]+)/web-sso", p)
        if m:
            key = m.group(1)
            with DEVICES_LOCK:
                rec = dict(DEVICES.get(key) or {})
            if not rec:
                return self._send_json(404, {"ok": False, "code": "DEVICE_NOT_FOUND",
                                              "error": devices_msg("errors", "DEVICE_NOT_FOUND")})
            try:
                url = _web_sso_url(rec)
            except DeviceError as e:
                return self._send_json(409, {"ok": False, "code": e.code,
                                              "error": str(e)})
            _audit_write("web_sso",
                         admin={"session": _audit_session_hash(self._cookie_token()),
                                "ip": self.client_address[0] if self.client_address else ""},
                         device={"key": key, "model": rec.get("model") or "",
                                 "ip": rec.get("ip") or ""},
                         result="ok")
            return self._send_json(200, {"ok": True, "url": url})

        m = re.fullmatch(r"/api/devices/([^/]+)/adb-grant", p)
        if m:
            key = m.group(1)
            raw = self._read_body(4096)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON",
                                              "error": devices_msg("errors", "BAD_JSON", detail="invalid")})
            permission = str(payload.get("permission") or "")
            action = str(payload.get("action") or "")
            if permission not in ("accessibility", "overlay", "battery", "notification_access",
                              "notifications", "device_owner", "profile_owner"):
                return self._send_json(400, {"ok": False, "code": "ADB_PERMISSION_INVALID",
                                              "error": devices_msg("errors", "ADB_PERMISSION_INVALID")})
            if action not in ("on", "off"):
                return self._send_json(400, {"ok": False, "code": "ADB_ACTION_INVALID",
                                              "error": devices_msg("errors", "ADB_ACTION_INVALID")})
            with DEVICES_LOCK:
                rec = dict(DEVICES.get(key) or {})
            if not rec:
                return self._send_json(404, {"ok": False, "code": "DEVICE_NOT_FOUND",
                                              "error": devices_msg("errors", "DEVICE_NOT_FOUND")})
            now = _now_ms()
            with ADB_RATE_LOCK:
                last = int(ADB_LAST_ACTION.get(key) or 0)
                if now - last < ADB_RATE_MS:
                    return self._send_json(429, {"ok": False, "code": "ADB_RATE_LIMITED",
                                                  "error": devices_msg("errors", "ADB_RATE_LIMITED")})
                ADB_LAST_ACTION[key] = now
            started = time.time()
            try:
                sdk = _adb_grant(rec, permission, action)
                result = "ok"
                code = ""
                message = ""
            except DeviceError as e:
                sdk = int(rec.get("android_sdk") or 0)
                result = "failed"
                code = e.code
                message = str(e) or devices_msg("errors", e.code)
            except Exception as e:
                sdk = int(rec.get("android_sdk") or 0)
                result = "failed"
                code = "ADB_FAILED"
                message = devices_msg("errors", "ADB_FAILED", detail=str(e))
            duration = int((time.time() - started) * 1000)
            _audit_write("adb_grant",
                         admin={"session": _audit_session_hash(self._cookie_token()),
                                "ip": self.client_address[0] if self.client_address else ""},
                         device={"key": key, "model": rec.get("model") or "",
                                 "ip": rec.get("ip") or "", "sdk": sdk},
                         permission=permission, action=action,
                         result=result, code=code, duration_ms=duration,
                         output=message[:500])
            if result == "ok":
                with DEVICES_LOCK:
                    target = DEVICES.get(key)
                    if target:
                        if permission == "battery":
                            target["battery_state"] = "IGNORED" if action == "on" else "NOT_IGNORED"
                        elif permission in ("device_owner", "profile_owner"):
                            target[permission] = (action == "on")
                        else:
                            perms = target.setdefault("permissions", {})
                            if isinstance(perms, dict):
                                perms[permission] = (action == "on")
                        _save_devices_unlocked()
            if result != "ok":
                status = 429 if code == "ADB_RATE_LIMITED" else (
                    503 if code == "ADB_BINARY_MISSING" else (
                    504 if code == "ADB_TIMEOUT" else 409))
                return self._send_json(status, {"ok": False, "code": code, "error": message})
            return self._send_json(200, {"ok": True, "permission": permission,
                                          "action": action, "sdk": sdk})
        if p == "/api/devices/upgrade":
            q = parse_qs(u.query)
            key = (q.get("key") or [""])[0]
            if not key:
                return self._send_json(400, {"ok": False, "code": "KEY_REQUIRED", "error": devices_msg("errors", "KEY_REQUIRED")})
            data = self._read_body(MAX_BODY_APK)
            try:
                sha_hint = (q.get("sha") or [""])[0]
                task = create_update_task(key, data, (q.get("name") or ["update.apk"])[0],
                                          (q.get("force") or ["0"])[0] == "1",
                                          sha_hint)
            except Exception as e:
                return self._send_devices_error(e, "UPGRADE_FAILED")
            with DEVICES_LOCK:
                rec = dict(DEVICES.get(key) or {})
            _audit_write("update_create",
                         admin={"session": _audit_session_hash(self._cookie_token()),
                                "ip": self.client_address[0] if self.client_address else ""},
                         device={"key": key, "model": rec.get("model") or "",
                                 "ip": rec.get("ip") or ""},
                         source="existing" if sha_hint else "upload",
                         sha256=task.get("sha256") or "",
                         name=task.get("name") or "",
                         force=bool(task.get("force")))
            return self._send_json(200, {"ok": True, "task": _update_view(task)})

        m = re.fullmatch(r"/api/devices/([^/]+)/adb-upgrade", p)
        if m:
            key = m.group(1)
            q = parse_qs(u.query)
            raw = self._read_body(MAX_BODY_APK)
            with DEVICES_LOCK:
                rec = dict(DEVICES.get(key) or {})
            if not rec:
                return self._send_json(404, {"ok": False, "code": "DEVICE_NOT_FOUND",
                                              "error": devices_msg("errors", "DEVICE_NOT_FOUND")})
            sha_hint = (q.get("sha") or [""])[0].strip().lower()
            name = (q.get("name") or ["update.apk"])[0]
            if sha_hint:
                if not re.fullmatch(r"[0-9a-f]{64}", sha_hint):
                    return self._send_json(400, {"ok": False, "code": "BAD_SHA",
                                                  "error": devices_msg("errors", "BAD_SHA")})
                apk_path = os.path.join(UPDATES_DIR, sha_hint + ".apk")
                if not os.path.isfile(apk_path):
                    return self._send_json(404, {"ok": False, "code": "APK_NOT_FOUND",
                                                  "error": devices_msg("errors", "APK_NOT_FOUND")})
                sha = sha_hint
                meta = next((it for it in _load_updates_index() if it.get("sha256") == sha), {})
                name = meta.get("original_name") or name
            else:
                try:
                    sha, apk_path, name, _size = _save_update_apk(raw, name)
                except DeviceError as e:
                    return self._send_json(400, {"ok": False, "code": e.code, "error": str(e)})
            started = time.time()
            try:
                output = _adb_install_apk(rec, apk_path)
                result = "ok"
                code = ""
                error = ""
            except DeviceError as e:
                result = "failed"
                code = e.code
                error = str(e)
                output = error
            duration = int((time.time() - started) * 1000)
            _audit_write("adb_upgrade",
                         admin={"session": _audit_session_hash(self._cookie_token()),
                                "ip": self.client_address[0] if self.client_address else ""},
                         device={"key": key, "model": rec.get("model") or "",
                                 "ip": rec.get("ip") or ""},
                         sha256=sha, name=name, result=result, code=code,
                         duration_ms=duration, output=output[:500])
            if result != "ok":
                log_text = "\n".join([
                    "time=" + datetime.datetime.now().isoformat(timespec="seconds"),
                    "device=" + key + " model=" + str(rec.get("model") or "") + " ip=" + str(rec.get("ip") or ""),
                    "apk=" + name + " sha256=" + sha,
                    "code=" + code,
                    "output=" + output,
                ])
                _keep_adb_fail_logs(sha, log_text)
                status = 504 if code == "ADB_TIMEOUT" else 409
                return self._send_json(status, {
                    "ok": False, "code": code, "error": error,
                    "sha256": sha, "name": name,
                    "log_url": "/api/device-updates/adb/" + sha + "/log",
                })
            return self._send_json(200, {"ok": True, "method": "adb",
                                          "sha256": sha, "name": name,
                                          "output": output[:500]})

        if p == "/api/devices/clear":
            clear_devices()
            return self._send_json(200, {"ok": True})

        if p == "/api/devices/refresh":
            raw = self._read_body(MAX_BODY_DEVICE)
            if not raw:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": devices_msg("errors", "BAD_JSON", detail="empty")})
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
                key = str(payload.get("key") or "")
                with DEVICES_LOCK:
                    rec = dict(DEVICES.get(key) or {})
                if not rec:
                    raise DeviceError("DEVICE_NOT_FOUND")
                _validate_device_refresh(rec)
            except Exception as e:
                return self._send_devices_error(e, "REFRESH_FAILED")
            threading.Thread(target=_run_device_refresh_async, args=(key, rec),
                             daemon=True).start()
            return self._send_json(202, {"ok": True, "queued": True})

        if p == "/api/devices/delete":
            raw = self._read_body(MAX_BODY_DEVICE)
            if not raw:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": devices_msg("errors", "BAD_JSON", detail="empty")})
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
                delete_device(str(payload.get("key") or ""))
            except Exception as e:
                return self._send_devices_error(e, "DEVICE_DELETE_INVALID")
            return self._send_json(200, {"ok": True})

        if p == "/api/devices/merge":
            raw = self._read_body(MAX_BODY_DEVICE)
            if not raw:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": devices_msg("errors", "BAD_JSON", detail="empty")})
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
                merge_devices(str(payload.get("source_key") or ""), str(payload.get("target_key") or ""))
            except Exception as e:
                return self._send_devices_error(e, "DEVICE_MERGE_INVALID")
            return self._send_json(200, {"ok": True})

        if p == "/api/devices/port":
            raw = self._read_body(MAX_BODY_DEVICE)
            if not raw:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": devices_msg("errors", "BAD_JSON", detail="empty")})
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
                set_manual_port(str(payload.get("key") or ""), payload.get("port"))
            except Exception as e:
                return self._send_devices_error(e, "PORT_INVALID")
            return self._send_json(200, {"ok": True})

        if p == "/api/devices/rename":
            raw = self._read_body(MAX_BODY_DEVICE)
            if not raw:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON",
                                             "error": devices_msg("errors", "BAD_JSON", detail="empty")})
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
                name = set_display_name(str(payload.get("key") or ""), payload.get("name"))
            except Exception as e:
                return self._send_devices_error(e, "DEVICE_NAME_INVALID")
            return self._send_json(200, {"ok": True, "display_name": name})

        if p == "/api/questions/save":
            raw = self._read_body(MAX_BODY_QUESTION)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": admin_msg("errors", "BAD_JSON", detail=e)})
            q = payload.get("question") if isinstance(payload.get("question"), dict) else payload
            q = dict(q)
            old_id = str(payload.get("old_id") or q.pop("_old_id", "") or "")
            q.pop("_old_id", None)
            qid = str(q.get("id", "") or "").strip()
            issues = _question_issues(q)
            if issues:
                code, field, params = issues[0]
                return self._send_json(400, {"ok": False, "code": code, "field": field,
                                             "error": admin_msg("errors", code, **params)})
            q["type"] = normalize_question_type(q.get("type"))
            qid = str(q.get("id", "") or "").strip()
            failure = None
            with BANK_LOCK:
                current = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
                questions = current.get("questions") or []
                # id 生成必须在锁内，否则并发新增同类题会算出同一个 id（复审 R-11）
                if not qid:
                    qid = old_id or _next_question_id(
                        current, str(q.get("subject", "") or ""),
                        _safe_int(q.get("grade")) or 0)
                    q["id"] = qid
                idx = -1
                if old_id:
                    idx = next((i for i, x in enumerate(questions) if str(x.get("id", "")) == old_id), -1)
                    if idx < 0:
                        failure = (404, {"ok": False, "code": "ID_NOT_FOUND", "field": "id",
                                         "error": admin_msg("errors", "ID_NOT_FOUND")})
                if failure is None and qid and any(
                        str(x.get("id", "")) == qid for i, x in enumerate(questions) if i != idx):
                    failure = (409, {"ok": False, "code": "ID_EXISTS", "field": "id",
                                     "error": admin_msg("errors", "ID_EXISTS")})
                if failure is None:
                    key = _import_dup_key(q)
                    for i, x in enumerate(questions):
                        if i != idx and _import_dup_key(x) == key:
                            failure = (409, {"ok": False, "code": "DUPLICATE_QUESTION", "field": "stem",
                                             "error": admin_msg("errors", "DUPLICATE_QUESTION",
                                                                id=x.get("id", ""))})
                            break
                if failure is None:
                    if idx >= 0:
                        _carry_review_fields(q, questions[idx])
                        questions[idx] = q
                    else:
                        questions.append(q)
                    current["questions"] = questions
                    try:
                        # 单题保存跳过全量备份：导入/恢复/删题才是结构性变更（复审 R-10）
                        _save_bank_unlocked(current, backup=False)
                    except Exception as e:
                        failure = (500, {"ok": False, "code": "SAVE_FAILED",
                                         "error": admin_msg("errors", "SAVE_FAILED", detail=e)})
            if failure is not None:
                return self._send_json(failure[0], failure[1])
            return self._send_json(200, {"ok": True, "question": q})

        if p == "/api/questions/delete":
            raw = self._read_body(MAX_BODY_QUESTION)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "error": admin_msg("errors", "BAD_JSON", detail=e)})
            ids = payload.get("ids") if isinstance(payload.get("ids"), list) else []
            ids = {str(x) for x in ids}
            failure = None
            removed = 0
            with BANK_LOCK:
                current = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
                before = len(current.get("questions") or [])
                current["questions"] = [q for q in (current.get("questions") or [])
                                        if str(q.get("id", "")) not in ids]
                removed = before - len(current["questions"])
                if removed:
                    try:
                        _save_bank_unlocked(current)
                    except Exception as e:
                        failure = (500, {"ok": False, "code": "SAVE_FAILED",
                                         "error": admin_msg("errors", "SAVE_FAILED", detail=e)})
                        removed = 0
            if failure is not None:
                return self._send_json(failure[0], failure[1])
            return self._send_json(200, {"ok": True, "deleted": removed})

        if p == "/api/question-review":
            raw = self._read_body(MAX_BODY_QUESTION)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON",
                                             "error": admin_msg("errors", "BAD_JSON", detail=e)})
            qid = str(payload.get("question_id") or payload.get("id") or "").strip()
            if not qid:
                return self._send_json(400, {"ok": False, "code": "QUESTION_ID_REQUIRED",
                                             "field": "question_id",
                                             "error": admin_msg("errors", "QUESTION_ID_REQUIRED")})
            pending = _flag_on(payload.get("pending", True))
            child = str(payload.get("child_id") or "").strip()[:64]
            now_ms = int(time.time() * 1000)

            def mutate(data):
                for item in data.get("questions") or []:
                    if str(item.get("id", "")) == qid:
                        item["review_pending"] = pending
                        if pending:
                            item["review_flag_at"] = now_ms
                            if child:
                                item["review_flag_by"] = child
                        # 撤销只清 pending：不写 review_done_at（D-42，撤销 != 复核完成）
                        return True, True
                return False, False

            found = _mutate_bank(mutate)
            if not found:
                return self._send_json(404, {"ok": False, "code": "ID_NOT_FOUND",
                                             "field": "question_id",
                                             "error": admin_msg("errors", "ID_NOT_FOUND")})
            return self._send_json(200, {"ok": True, "pending": pending})

        if p == "/api/questions/review-done":
            raw = self._read_body(MAX_BODY_QUESTION)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON",
                                             "error": admin_msg("errors", "BAD_JSON", detail=e)})
            ids = payload.get("ids") if isinstance(payload.get("ids"), list) else []
            ids = {str(x) for x in ids}
            single = str(payload.get("id") or "").strip()
            if single:
                ids.add(single)
            if not ids:
                return self._send_json(400, {"ok": False, "code": "QUESTION_ID_REQUIRED",
                                             "field": "id",
                                             "error": admin_msg("errors", "QUESTION_ID_REQUIRED")})
            now_ms = int(time.time() * 1000)

            def mutate(data):
                updated = 0
                for item in data.get("questions") or []:
                    if str(item.get("id", "")) in ids and _flag_on(item.get("review_pending")):
                        item["review_pending"] = False
                        item["review_done_at"] = now_ms
                        updated += 1
                return updated, updated > 0

            updated = _mutate_bank(mutate)
            return self._send_json(200, {"ok": True, "updated": updated})

        if p == "/api/subjects":
            raw = self._read_body(MAX_BODY_SUBJECT)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "BAD_JSON", "field": "", "error": admin_msg("errors", "BAD_JSON", detail=e)})
            action = payload.get("action")
            try:
                if action == "add":
                    subj = payload.get("subject") or {}
                    return self._send_json(200, {"ok": True, "result": op_add_subject(subj.get("name"), subj.get("prefix"))})
                elif action == "update":
                    subj = payload.get("subject") or {}
                    return self._send_json(200, {"ok": True, "result": op_update_subject(payload.get("old_name"), subj.get("name"), subj.get("prefix"))})
                elif action == "delete":
                    return self._send_json(200, {"ok": True, "result": op_delete_subject(payload.get("name"))})
                else:
                    return self._send_json(400, {"ok": False, "error": admin_msg("errors", "UNKNOWN_ACTION", action=action)})
            except AdminError as e:
                return self._send_json(400, {"ok": False, "code": e.code, "field": e.field,
                                             "error": str(e)})
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "SUBJECT_ERROR", "field": "",
                                             "error": admin_msg("errors", "SUBJECT_ERROR", detail=e)})

        if p == "/api/import":
            query = {k: v[0] for k, v in parse_qs(u.query).items()}
            typ = (query.get("type") or "json").lower()
            update_existing = query.get("update", "0") in ("1", "true", "yes")
            raw = self._read_body(MAX_BODY_IMPORT)
            if typ == "xlsx":
                try:
                    # 逐条目真实读取，边读边累计：central directory 里的 file_size
                    # 可以被伪造，不能作为唯一依据（复审 N-46）
                    too_large = False
                    with zipfile.ZipFile(io.BytesIO(raw)) as zf:
                        total_uncompressed = 0
                        for name in zf.namelist():
                            with zf.open(name) as member:
                                while True:
                                    chunk = member.read(65536)
                                    if not chunk:
                                        break
                                    total_uncompressed += len(chunk)
                                    if total_uncompressed > MAX_XLSX_UNCOMPRESSED:
                                        too_large = True
                                        break
                            if too_large:
                                break
                    if too_large:
                        return self._send_json(413, {
                            "ok": False, "code": "PAYLOAD_TOO_LARGE",
                            "error": admin_msg("errors", "IMPORT_XLSX_TOO_LARGE",
                                               limit=_human_bytes(MAX_XLSX_UNCOMPRESSED))})
                except zipfile.BadZipFile:
                    pass
                if not HAS_OPENPYXL:
                    return self._send_json(500, {"ok": False, "code": "FEATURE_UNAVAILABLE", "error": admin_msg("errors", "OPENPYXL_MISSING")})
                try:
                    imported, meta, skipped_blank, skipped_type = parse_xlsx_to_questions(raw)
                except Exception as e:
                    return self._send_json(400, {"ok": False, "code": "IMPORT_XLSX_PARSE_FAILED", "field": "", "error": admin_msg("errors", "IMPORT_XLSX_PARSE_FAILED", detail=e)})
                if not imported:
                    return self._send_json(400, {"ok": False, "code": "IMPORT_XLSX_EMPTY", "field": "", "error": admin_msg("errors", "IMPORT_XLSX_EMPTY")})
                try:
                    result = self._merge_imported(imported, meta, None, update_existing)
                    result["skipped_blank_rows"] = skipped_blank
                    result["skipped_type"] = skipped_type
                    return self._send_json(200, result)
                except Exception as e:
                    return self._send_json(500, {"ok": False, "code": "IMPORT_WRITE_FAILED", "field": "", "error": admin_msg("errors", "IMPORT_WRITE_FAILED", detail=e)})
            try:
                imported, meta, subjects_hint, skipped_blank, skipped_type = parse_json_to_questions(raw)
            except AdminError as e:
                return self._send_json(400, {"ok": False, "code": e.code, "field": e.field, "error": str(e)})
            except Exception as e:
                return self._send_json(400, {"ok": False, "code": "IMPORT_JSON_PARSE_FAILED", "field": "", "error": admin_msg("errors", "IMPORT_JSON_PARSE_FAILED", detail=e)})
            if not imported:
                return self._send_json(400, {"ok": False, "code": "IMPORT_JSON_EMPTY", "field": "", "error": admin_msg("errors", "IMPORT_JSON_EMPTY")})
            try:
                result = self._merge_imported(imported, meta, subjects_hint, update_existing)
                result["skipped_blank_rows"] = skipped_blank
                result["skipped_type"] = skipped_type
                return self._send_json(200, result)
            except Exception as e:
                return self._send_json(500, {"ok": False, "code": "IMPORT_WRITE_FAILED", "field": "", "error": admin_msg("errors", "IMPORT_WRITE_FAILED", detail=e)})

        if p == "/api/restore":
            with BANK_LOCK:
                if not os.path.exists(BANK_BAK):
                    return self._send_json(404, {"ok": False, "code": "BACKUP_NOT_FOUND", "error": admin_msg("errors", "BACKUP_NOT_FOUND")})
                try:
                    # 恢复前先把当前题库另存一份，误点“恢复”后还能回退（复审 N-17）
                    if os.path.exists(BANK):
                        try:
                            shutil.copyfile(BANK, BANK + ".pre-restore")
                        except Exception as copy_err:
                            print("pre-restore backup failed: %s" % copy_err, file=sys.stderr)
                    with open(BANK_BAK, encoding="utf-8") as f:
                        restored = json.load(f)
                    if not isinstance(restored, dict) or not isinstance(restored.get("questions"), list):
                        raise ValueError(admin_msg("errors", "BACKUP_INVALID"))
                    _save_bank_unlocked(restored, backup=False)
                except Exception as e:
                    return self._send_json(500, {"ok": False, "code": "RESTORE_FAILED", "error": admin_msg("errors", "RESTORE_FAILED", detail=e)})
            return self._send_json(200, {"ok": True})

        if p == "/api/reset":
            return self._send_json(501, {"ok": False, "code": "FEATURE_UNAVAILABLE", "error": admin_msg("errors", "RESET_UNAVAILABLE")})

        if p == "/api/mastery/reset":
            raw = self._read_body(MAX_BODY_SUBJECT)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": admin_msg("errors", "BAD_JSON", detail=e)})
            reset_all = bool(payload.get("all"))
            cid = payload.get("child_id")
            if isinstance(cid, str) and cid == "_stats":
                return self._send_json(400, {"ok": False, "code": "MASTERY_CHILD_INVALID",
                                             "field": "child_id",
                                             "error": admin_msg("errors", "BAD_PARAMS")})
            if not reset_all and not cid:
                return self._send_json(400, {"ok": False, "code": "MASTERY_CHILD_REQUIRED",
                                             "field": "child_id",
                                             "error": admin_msg("errors", "MASTERY_CHILD_REQUIRED")})
            failure = None
            removed = None
            count = 0
            try:
                with MASTERY_LOCK:
                    if reset_all:
                        mastery.clear(); removed = "all"
                    else:
                        removed = cid if cid in mastery else None
                        mastery.pop(cid, None)
                        stats_all = mastery.get("_stats", {})
                        stats_all.pop(cid, None)
                        if not stats_all:
                            mastery.pop("_stats", None)
                    count = len([k for k in mastery if k != "_stats"])
                    _save_mastery_unlocked()
            except Exception as e:
                failure = (500, {"ok": False, "code": "MASTERY_WRITE_FAILED", "field": "",
                                 "error": admin_msg("errors", "MASTERY_WRITE_FAILED", detail=e)})
            if failure is not None:
                return self._send_json(failure[0], failure[1])
            return self._send_json(200, {"ok": True, "removed": removed, "count": count})

        if p == "/api/submit":
            form = {k: v[0] for k, v in parse_qs(
                self._read_body(MAX_BODY_SUBJECT).decode("utf-8", "replace")).items()}
            child_id = str(form.get("child_id", "") or "").strip()
            try:
                touch_fetch_device(child_id, self.client_address[0])
            except Exception:
                pass
            try:
                results = json.loads(form.get("results", "[]"))
            except Exception:
                results = []
            if not isinstance(results, list):
                results = []

            with MASTERY_LOCK:
                if child_id and child_id != "_stats":
                    m = mastery.setdefault(child_id, {})
                    for r in results:
                        if not isinstance(r, dict):
                            continue
                        k = str(r.get("knowledge") or "").strip()
                        if not k or k == "_stats":
                            continue
                        v = m.get(k, 0.5)
                        m[k] = min(1.0, v + 0.15) if r.get("correct") else max(0.0, v - 0.2)

                # 可选：今日答题统计（旧 App 不传，保持兼容）
                stats_raw = form.get("stats", "")
                if stats_raw and child_id and child_id != "_stats":
                    try:
                        st = json.loads(stats_raw)
                    except Exception:
                        st = None
                    if isinstance(st, dict):
                        raw_day = str(st.get("date") or "").strip()
                        day = today_str() if not raw_day else today_str()
                        if re.fullmatch(r"\d{4}-\d{2}-\d{2}", raw_day):
                            try:
                                datetime.date.fromisoformat(raw_day)
                                day = raw_day
                            except ValueError:
                                day = today_str()
                        if day:
                            def _int(key):
                                try: return max(0, int(st.get(key, 0)))
                                except Exception: return 0
                            entry = {
                                "answered": _int("answered"),
                                "correct": _int("correct"),
                                "wrong": _int("wrong"),
                                "lock_rounds": _int("lock_rounds"),
                                "practice_rounds": _int("practice_rounds"),
                                "watch_seconds": _int("watch_seconds"),
                            }
                            mastery.setdefault("_stats", {}).setdefault(child_id, {})[day] = entry

                if child_id:
                    _save_mastery_unlocked()
            return self._send_tv_json(200, {"ok": True})

        return self._send_json(404, {"error": admin_msg("errors", "NOT_FOUND")})


class BoundedThreadingHTTPServer(ThreadingHTTPServer):
    """固定线程池 + 最大连接数，避免每连接无限建线程。"""

    daemon_threads = True
    request_queue_size = 32

    def __init__(self, server_address, handler_class):
        super().__init__(server_address, handler_class)
        self._slots = threading.BoundedSemaphore(MAX_CONNECTIONS)
        self._pool = ThreadPoolExecutor(max_workers=MAX_WORKERS,
                                        thread_name_prefix="kidslock-http")

    def process_request(self, request, client_address):
        if not self._slots.acquire(blocking=False):
            try:
                self.shutdown_request(request)
            except Exception:
                pass
            return
        try:
            self._pool.submit(self.process_request_thread, request, client_address)
        except Exception:
            self._slots.release()
            try:
                self.shutdown_request(request)
            except Exception:
                pass

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self._slots.release()

    def server_close(self):
        super().server_close()
        self._pool.shutdown(wait=False)


def _access_host():
    """日志里展示的可访问地址：优先 KIDSLOCK_HOST，其次本机出口 IP。"""
    host = os.environ.get("KIDSLOCK_HOST", "").strip()
    if host:
        return host
    sock = None
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.connect(("223.5.5.5", 80))
        return sock.getsockname()[0]
    except Exception:
        return "127.0.0.1"
    finally:
        if sock is not None:
            sock.close()


if __name__ == "__main__":
    try:
        _init_admin_auth()
    except Exception as e:
        print("管理员认证初始化失败：%s" % e, flush=True)
        sys.exit(1)
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8000
    host = _access_host()
    print(admin_msg("logs", "BANK_LOADED", path=BANK, count=len(QUESTIONS),
                    subjects=len(BANK_DATA.get("subjects", []))), flush=True)
    print(admin_msg("logs", "MASTERY_PATH", path=MASTERY_FILE), flush=True)
    print(admin_msg("logs", "OPENPYXL_INSTALLED" if HAS_OPENPYXL else "OPENPYXL_MISSING"), flush=True)
    print(admin_msg("logs", "API_URL", host=host, port=port), flush=True)
    print(admin_msg("logs", "ADMIN_URL", host=host, port=port), flush=True)
    _adb_startup_check()
    start_probe_thread()
    BoundedThreadingHTTPServer(("0.0.0.0", port), H).serve_forever()
