# 儿童锁屏 · 题库后台（Python 3，需 openpyxl：pip install openpyxl）
# 用法：python3 server.py [端口]       默认端口 8000
#   答题接口：  /api/next   /api/submit
#   编辑后台：  http://0.0.0.0:8000/admin
import json, random, os, sys, threading, tempfile, io, re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

try:
    import openpyxl
    from openpyxl import Workbook, load_workbook
    from openpyxl.styles import Font, PatternFill, Alignment, Border, Side
    from openpyxl.utils import get_column_letter
    HAS_OPENPYXL = True
except ImportError:
    HAS_OPENPYXL = False

DIR = os.path.dirname(os.path.abspath(__file__))
BANK = os.path.join(DIR, "questions.json")
if not os.path.exists(BANK):
    BANK = os.path.join(DIR, "..", "app", "src", "main", "assets", "questions.json")
BANK = os.path.abspath(BANK)

BANK_LOCK = threading.Lock()

DEFAULT_SUBJECT_PREFIX = {
    "语文": "chinese", "数学": "math", "英语": "english", "荷兰语": "dutch",
    "物理": "physics", "化学": "chemistry", "生物": "biology", "历史": "history",
    "地理": "geography", "道德与法治": "moral", "科学": "science", "政治": "politics",
}


def _normalize_subject_prefix(name, used):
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
    with open(BANK, encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict) or not isinstance(data.get("questions"), list):
        raise ValueError("questions.json 格式错误：需要顶层包含 questions 数组")
    return _ensure_subjects(data)

BANK_DATA = load_bank()
QUESTIONS = BANK_DATA["questions"]

MASTERY_FILE = os.path.join(DIR, "mastery.json")
mastery = json.load(open(MASTERY_FILE, encoding="utf-8")) if os.path.exists(MASTERY_FILE) else {}
MASTERY_LOCK = threading.Lock()


def save_mastery():
    with MASTERY_LOCK:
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


def today_str():
    return __import__("datetime").date.today().isoformat()


def _snapshot():
    with BANK_LOCK:
        return json.loads(json.dumps(BANK_DATA, ensure_ascii=False))


def save_bank(data: dict) -> None:
    global BANK_DATA, QUESTIONS
    if not isinstance(data, dict) or not isinstance(data.get("questions"), list):
        raise ValueError("数据格式错误：需要顶层包含 questions 数组")
    data = _ensure_subjects(data)
    with BANK_LOCK:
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


# ==================== 查重 ====================
_WS_RE = re.compile(r'\s+')
def _norm_text(s) -> str:
    return _WS_RE.sub(' ', str(s if s is not None else '').strip())

def _question_dup_key(q: dict) -> str:
    subject = _norm_text(q.get("subject", ""))
    stem = _norm_text(q.get("stem", ""))
    qtype = (q.get("type") or "choice").strip()
    if qtype == "bool":
        return subject + "||" + stem + "||<BOOL>"
    opts = sorted(_norm_text(o) for o in (q.get("options") or []) if _norm_text(o))
    return subject + "||" + stem + "||" + "|".join(opts)

def _import_dup_key(q: dict) -> str:
    try:
        grade = int(q.get("grade", 0) or 0)
    except (ValueError, TypeError):
        grade = 0
    return str(grade) + "||" + _question_dup_key(q)


def _find_duplicates(questions: list) -> dict:
    seen = {}
    for q in questions:
        seen.setdefault(_import_dup_key(q), []).append(str(q.get("id", "")))
    return {k: v for k, v in seen.items() if len(v) > 1}


# ==================== 出题时选项乱序 ====================
def _shuffle_options_for_output(q: dict) -> dict:
    """返回题目副本，选择题的 options 乱序；判断题保持原样。"""
    q2 = dict(q)
    qtype = (q.get("type") or "choice").strip()
    if qtype == "choice":
        opts = list(q.get("options") or [])
        random.shuffle(opts)
        q2["options"] = opts
    return q2


# ==================== 学科操作 ====================
def op_add_subject(name: str, prefix: str):
    name = (name or "").strip(); prefix = (prefix or "").strip().lower()
    if not name: raise ValueError("学科名称不能为空")
    if not prefix: raise ValueError("缩写词不能为空")
    if not re.fullmatch(r'[a-z][a-z0-9_]*', prefix):
        raise ValueError("缩写词只能包含小写字母、数字、下划线，且以字母开头")
    new_data = _snapshot(); new_data = _ensure_subjects(new_data)
    if any(s.get("name") == name for s in new_data["subjects"]):
        raise ValueError(f"学科「{name}」已存在")
    if any(s.get("prefix") == prefix for s in new_data["subjects"]):
        raise ValueError(f"缩写词「{prefix}」已被使用")
    new_data["subjects"].append({"name": name, "prefix": prefix})
    save_bank(new_data)
    return {"name": name, "prefix": prefix}


def op_update_subject(old_name: str, new_name: str, new_prefix: str):
    old_name = (old_name or "").strip(); new_name = (new_name or "").strip()
    new_prefix = (new_prefix or "").strip().lower()
    if not old_name: raise ValueError("缺少原学科名称")
    if not new_name: raise ValueError("学科名称不能为空")
    if not new_prefix: raise ValueError("缩写词不能为空")
    if not re.fullmatch(r'[a-z][a-z0-9_]*', new_prefix):
        raise ValueError("缩写词只能包含小写字母、数字、下划线，且以字母开头")
    new_data = _snapshot(); new_data = _ensure_subjects(new_data)
    idx = None
    for i, s in enumerate(new_data["subjects"]):
        if s.get("name") == old_name: idx = i; break
    if idx is None: raise ValueError(f"学科「{old_name}」不存在")
    old_prefix = new_data["subjects"][idx].get("prefix", "")
    name_changed = (new_name != old_name); prefix_changed = (new_prefix != old_prefix)
    for i, s in enumerate(new_data["subjects"]):
        if i == idx: continue
        if name_changed and s.get("name") == new_name:
            raise ValueError(f"学科「{new_name}」已存在")
        if prefix_changed and s.get("prefix") == new_prefix:
            raise ValueError(f"缩写词「{new_prefix}」已被使用")
    if name_changed:
        for q in new_data["questions"]:
            if q.get("subject") == old_name: q["subject"] = new_name
    renames = []
    if prefix_changed and old_prefix:
        old_re = re.compile(r'^' + re.escape(old_prefix) + r'(_|$)')
        for q in new_data["questions"]:
            if q.get("subject") != new_name: continue
            qid = q.get("id", "")
            if old_re.match(qid):
                renames.append((q, new_prefix + qid[len(old_prefix):]))
        other_ids = {q.get("id") for q in new_data["questions"] if q.get("subject") != new_name}
        new_ids_set = set(); conflicts = []
        for _, nid in renames:
            if nid in other_ids or nid in new_ids_set: conflicts.append(nid)
            new_ids_set.add(nid)
        if conflicts:
            raise ValueError("ID 冲突：" + ", ".join(conflicts[:5]) + ("..." if len(conflicts) > 5 else ""))
        for q, nid in renames: q["id"] = nid
    new_data["subjects"][idx] = {"name": new_name, "prefix": new_prefix}
    save_bank(new_data)
    return {"name": new_name, "prefix": new_prefix,
            "renamed": name_changed, "prefix_changed": prefix_changed,
            "id_updated": len(renames) if prefix_changed and old_prefix else 0}


def op_delete_subject(name: str):
    name = (name or "").strip()
    if not name: raise ValueError("缺少学科名称")
    new_data = _snapshot(); new_data = _ensure_subjects(new_data)
    idx = None
    for i, s in enumerate(new_data["subjects"]):
        if s.get("name") == name: idx = i; break
    if idx is None: raise ValueError(f"学科「{name}」不存在")
    cnt = sum(1 for q in new_data["questions"] if q.get("subject") == name)
    if cnt > 0:
        raise ValueError(f"学科「{name}」下仍有 {cnt} 道题目，不能删除。请先删除或迁移这些题目。")
    del new_data["subjects"][idx]
    save_bank(new_data)
    return {"name": name, "deleted": True}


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
    if not HAS_OPENPYXL: raise RuntimeError("缺少 openpyxl，请先执行：pip install openpyxl")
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


def parse_xlsx_to_questions(raw: bytes):
    if not HAS_OPENPYXL: raise RuntimeError("缺少 openpyxl，请先执行：pip install openpyxl")
    wb = load_workbook(io.BytesIO(raw), data_only=True)
    ws = wb.worksheets[0]
    rows = list(ws.iter_rows(values_only=True))
    if not rows: raise ValueError("Excel 为空")
    header = [str(x).strip() if x is not None else "" for x in rows[0]]
    col_map = {}
    for i, h in enumerate(header):
        if h in HEADER_TO_FIELD: col_map[i] = HEADER_TO_FIELD[h]
    if "id" not in col_map.values(): raise ValueError("Excel 缺少必需列：ID")
    questions = []; skipped_blank = 0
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
        _type = str(rec.get("type", "") or "").strip()
        if _type in ("选择题", "选择"):
            rec["type"] = "choice"
        elif _type in ("判断题", "判断"):
            rec["type"] = "bool"
        else:
            rec["type"] = _type or "choice"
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
    return questions, meta, skipped_blank


def normalize_imported_question(q: dict) -> dict:
    rec = {
        "id": str(q.get("id", "")).strip(),
        "subject": str(q.get("subject", "") or "").strip(),
        "grade": 0,
        "edition": str(q.get("edition", "") or "").strip(),
        "unit": str(q.get("unit", "") or "").strip(),
        "knowledge": str(q.get("knowledge", "") or "").strip(),
        "type": str(q.get("type", "choice") or "choice").strip() or "choice",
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
    opts = q.get("options") or []
    if isinstance(opts, list):
        rec["options"] = [str(o).strip() for o in opts if str(o).strip()]
    elif isinstance(opts, str):
        rec["options"] = [p.strip() for p in opts.split("|") if p.strip()]
    return rec


def parse_json_to_questions(raw: bytes):
    try:
        data = json.loads(raw.decode("utf-8-sig"))
    except Exception as e:
        raise ValueError("JSON 解析失败: " + str(e))
    meta = None; subjects_hint = None
    if isinstance(data, list):
        raw_questions = data
    elif isinstance(data, dict):
        raw_questions = data.get("questions")
        if raw_questions is None: raise ValueError("JSON 文件缺少 questions 字段")
        if isinstance(data.get("meta"), dict): meta = data["meta"]
        if isinstance(data.get("subjects"), list): subjects_hint = data["subjects"]
    else:
        raise ValueError("JSON 文件格式不正确：需要对象或数组")
    if not isinstance(raw_questions, list): raise ValueError("questions 必须是数组")
    questions = []; skipped_blank = 0
    for q in raw_questions:
        if not isinstance(q, dict): skipped_blank += 1; continue
        rec = normalize_imported_question(q)
        questions.append(rec)
    return questions, meta, subjects_hint, skipped_blank

# ---------------- HTML（前半：CSS + 弹窗结构） ----------------
ADMIN_HTML_PART1 = r"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>题库后台 · 编辑器</title>
<link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/font-awesome/6.0.0-beta3/css/all.min.css">
<style>
  *{margin:0;padding:0;box-sizing:border-box;font-family:'Segoe UI',Roboto,system-ui,sans-serif}
  body{background:#f4f7fb;padding:24px 20px}
  .app{max-width:1500px;margin:0 auto;background:#fff;border-radius:28px;box-shadow:0 20px 40px -12px rgba(0,20,30,.15);padding:28px 32px 32px}
  h1{font-size:26px;font-weight:600;color:#0b2b3c;display:flex;align-items:center;gap:10px;margin-bottom:8px}
  .subhead{color:#54738a;font-size:14px;margin-bottom:22px;border-left:3px solid #2f8fbb;padding:10px 16px;background:#f0f7fc;border-radius:0 12px 12px 0;line-height:1.6;word-break:break-all}
  .toolbar{display:flex;flex-wrap:wrap;align-items:center;justify-content:space-between;gap:14px;margin-bottom:20px}
  .btn-group{display:flex;flex-wrap:wrap;gap:10px}
  button{background:#fff;border:1px solid #cbdae6;border-radius:40px;padding:10px 18px;font-size:14px;font-weight:500;color:#1e4a62;display:inline-flex;align-items:center;gap:8px;cursor:pointer;transition:.15s;box-shadow:0 2px 4px rgba(0,0,0,.02)}
  button i{font-size:14px;color:#3e7a9b}
  button:hover:not(:disabled){background:#e5f0f8;border-color:#7fb3d0;transform:translateY(-1px)}
  button:disabled{opacity:.5;cursor:not-allowed}
  button.primary{background:#1d6f9c;border-color:#1d6f9c;color:#fff}
  button.primary i{color:#fff}
  button.primary:hover:not(:disabled){background:#0d5277}
  button.danger{background:#fff6f5;border-color:#f1b5b0;color:#b13e3e}
  button.danger i{color:#b13e3e}
  button.danger:hover:not(:disabled){background:#ffe5e2;border-color:#e0857c}
  .search-box{display:flex;align-items:center;background:#fff;border:1px solid #cbdae6;border-radius:40px;padding:4px 8px 4px 18px;min-width:260px}
  .search-box i{color:#7f9eb3;font-size:15px}
  .search-box input{border:none;padding:10px 8px;font-size:14px;width:100%;outline:none;background:transparent}
  .stats{white-space:nowrap;font-size:14px;color:#3e6a84;background:#e8f0f7;padding:6px 16px;border-radius:40px;font-weight:500}
  .stats .bad{background:#fdecea;color:#b13e3e;border:1px solid #f1b5b0;padding:3px 10px;border-radius:20px;font-weight:600;margin-left:6px}
  .filters{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
  .filters select{width:120px;min-width:120px;padding:9px 14px;border:1px solid #cbdae6;border-radius:40px;font-size:13.5px;background:#fff;color:#1e4a62;outline:none;cursor:pointer;min-width:120px;font-family:inherit;transition:.15s}
  .filters select:focus{border-color:#2f8fbb;outline:2px solid #a4cfeb}
  .filters select.active{background:#e5f0f8;border-color:#7fb3d0;font-weight:600;color:#0d5277}
  .filters button{padding:8px 12px}
  .table-container{border-radius:18px;border:1px solid #d8e4ed;overflow:auto;background:#fff;box-shadow:0 4px 12px rgba(0,20,30,.04);margin-bottom:20px;max-height:70vh}
  table{width:100%;border-collapse:collapse;min-width:1036px;table-layout:fixed;font-size:14px}
  th{text-align:left;padding:14px 10px;background:#f2f8fd;font-weight:600;color:#1b4c65;border-bottom:1px solid #d0e0ec;white-space:nowrap;font-size:12px;text-transform:uppercase;letter-spacing:.3px;position:sticky;top:0;z-index:1}
  td{padding:11px 10px;border-bottom:1px solid #e6eef5;vertical-align:middle;color:#1a3c4e}
  tbody tr:hover{background:#f8fcff}
  tbody tr.row-bad{background:#fff5f4}
  tbody tr.row-bad:hover{background:#ffeae7}
  .badge{display:inline-block;background:#daeaf3;padding:3px 10px;border-radius:20px;font-size:12px;font-weight:500;color:#1b5777;white-space:nowrap}
  .badge.sub{background:#c9e2f0}
  .badge.grade{background:#e1ddf7;color:#3c2b6b}
  .badge.type{background:#d6eef7;color:#0e5170}
  .badge.type-bool{background:#fde6cc;color:#8a531b}
  .opts{display:flex;flex-wrap:wrap;gap:5px;max-width:260px}
  .opt{background:#f1f6fa;border-radius:16px;padding:3px 9px;font-size:12px;color:#1a4c69;border:1px solid #c6d9e8;white-space:nowrap;max-width:200px;overflow:hidden;text-overflow:ellipsis}
  .ans{background:#d4edda;color:#0d5e2e;font-weight:600;border-radius:14px;padding:3px 11px;display:inline-block;font-size:13px;border:1px solid #a9d8b6;max-width:220px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;vertical-align:middle}
  .ans-bad{background:#fdecea;color:#b13e3e;border-color:#f1b5b0;font-weight:700}
  .warn-tag{display:inline-flex;align-items:center;gap:4px;color:#b13e3e;font-size:11.5px;font-weight:600;margin-right:6px;vertical-align:middle}
  .acts{display:flex;gap:6px;white-space:nowrap}
  .icon-btn{background:transparent;border:none;padding:7px 9px;border-radius:30px;cursor:pointer;color:#4e7b97;font-size:14px;transition:.1s}
  .icon-btn:hover{background:#e2eef8;color:#1f6285}
  .icon-btn.danger:hover{background:#ffe2df;color:#b13e3e}
  .code{font-size:11px;background:#f0f5f9;padding:2px 7px;border-radius:10px;font-family:ui-monospace,Menlo,Consolas,monospace}
  .footer{display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:14px}
  .imp-exp{display:flex;gap:10px;flex-wrap:wrap}
  .hidden{display:none}
  .status{font-size:13px;color:#54738a;display:flex;align-items:center;gap:6px}
  .modal{position:fixed;top:0;right:0;bottom:0;left:0;width:100%;height:100%;background:rgba(0,20,30,.5);-webkit-backdrop-filter:blur(4px);backdrop-filter:blur(4px);display:flex;align-items:center;justify-content:center;z-index:1000;visibility:hidden;opacity:0;transition:.15s}
  .modal.active{visibility:visible;opacity:1}
  .modal-box{background:#fff;border-radius:28px;max-width:820px;width:92%;max-height:88vh;overflow-y:auto;padding:26px 30px;box-shadow:0 30px 50px -10px rgba(0,0,0,.3)}
  .modal-box h2{font-size:21px;color:#0b2b3c;margin-bottom:16px;display:flex;align-items:center;gap:10px;flex-wrap:wrap}
  .grid{display:grid;grid-template-columns:1fr 1fr;gap:14px 18px}
  .fld{display:flex;flex-direction:column;gap:5px}
  .fld.full{grid-column:span 2}
  .fld label{font-size:12.5px;font-weight:600;color:#2b5c76;letter-spacing:.2px}
  .fld input,.fld select,.fld textarea{padding:9px 13px;border:1px solid #cbdae6;border-radius:14px;font-size:14px;background:#fbfdff;transition:.15s;font-family:inherit}
  .fld input:focus,.fld select:focus,.fld textarea:focus{outline:2px solid #a4cfeb;border-color:#2f8fbb;background:#fff}
  .fld input.bad-input{border-color:#e0857c;outline:2px solid #f4bcb5;background:#fff6f5}
  .fld textarea{min-height:64px;resize:vertical}
  .fld .hint{font-size:11.5px;color:#7f9eb3;line-height:1.4}
  .fld .hint .auto{color:#1d6f9c;font-weight:600}
  .opt-list{display:flex;flex-direction:column;gap:7px}
  .opt-row{display:flex;gap:7px;align-items:center}
  .opt-row input{flex:1}
  .modal-acts{display:flex;justify-content:flex-end;gap:12px;margin-top:24px}
  .toast{position:fixed;bottom:28px;left:50%;transform:translateX(-50%);background:#1d4c63;color:#fff;padding:11px 26px;border-radius:60px;font-size:14px;font-weight:500;box-shadow:0 10px 25px -5px rgba(0,0,0,.3);z-index:2000;opacity:0;transition:.2s;pointer-events:none;max-width:90vw}
  .toast.show{opacity:1}
  .empty,.loading{text-align:center;padding:60px 20px;color:#7f9eb3;font-size:15px}
  .loading i{margin-right:8px}
  .import-menu-wrap{position:relative}
  .import-menu{position:absolute;bottom:calc(100% + 8px);top:auto;left:0;background:#fff;border:1px solid #cbdae6;border-radius:16px;box-shadow:0 10px 30px -8px rgba(0,20,30,.25);padding:8px;display:none;z-index:50;min-width:220px}
  .import-menu.show{display:block}
  .import-menu button{display:flex;align-items:center;gap:10px;width:100%;border:none;background:transparent;box-shadow:none;border-radius:10px;padding:10px 14px;font-size:14px;font-weight:500;color:#1e4a62;text-align:left;transform:none}
  .import-menu button:hover{background:#e5f0f8;transform:none}
  .import-menu button i{color:#3e7a9b;width:18px;text-align:center}
  .m-child{border:1px solid #d8e4ed;border-radius:18px;padding:16px 18px;margin-bottom:14px;background:#fbfdff}
  .m-child-head{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:12px;flex-wrap:wrap}
  .m-child-name{font-size:15px;font-weight:600;color:#0b2b3c;display:flex;align-items:center;gap:8px}
  .m-child-name .dot{width:10px;height:10px;border-radius:50%;background:#2f8fbb;display:inline-block}
  .m-child-meta{font-size:12.5px;color:#6b8a9e}
  .m-child-actions{display:flex;gap:8px}
  .m-avg{background:#e8f0f7;color:#1d6f9c;font-weight:600;font-size:12.5px;padding:4px 12px;border-radius:20px}
  .m-list{display:flex;flex-direction:column;gap:7px}
  .m-row{display:grid;grid-template-columns:minmax(120px,1.4fr) 2fr 56px;gap:10px;align-items:center;font-size:13px}
  .m-k{color:#2b5c76;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .m-k .untrained{color:#a8bccb;font-style:italic;font-weight:400}
  .m-bar{height:10px;border-radius:6px;background:#e6eef5;overflow:hidden;position:relative}
  .m-bar > i{display:block;height:100%;border-radius:6px;transition:width .4s}
  .m-val{text-align:right;font-variant-numeric:tabular-nums;font-weight:600;color:#1e4a62}
  .m-empty{text-align:center;padding:40px;color:#7f9eb3;font-size:14px}
  .m-legend{display:flex;gap:16px;flex-wrap:wrap;font-size:12px;color:#54738a;margin-bottom:14px}
  .m-legend span{display:inline-flex;align-items:center;gap:5px}
  .m-legend i{width:10px;height:10px;border-radius:3px;display:inline-block}
  .subj-list{display:flex;flex-direction:column;gap:10px}
  .subj-row{display:flex;align-items:center;gap:12px;border:1px solid #d8e4ed;border-radius:16px;padding:12px 16px;background:#fbfdff}
  .subj-row-main{flex:1;min-width:0}
  .subj-name{font-size:15px;font-weight:600;color:#0b2b3c}
  .subj-meta{font-size:12.5px;color:#6b8a9e;margin-top:2px}
  .subj-prefix{background:#e8f0f7;color:#1d6f9c;font-family:ui-monospace,Menlo,Consolas,monospace;font-size:12px;padding:2px 8px;border-radius:8px;display:inline-block}
  .subj-count{background:#e1ddf7;color:#3c2b6b;font-size:12.5px;font-weight:600;padding:3px 10px;border-radius:20px;white-space:nowrap}
  .subj-actions{display:flex;gap:6px}
  .warn{background:#fff8e6;border:1px solid #f0d58c;color:#8a6d1b;border-radius:12px;padding:10px 14px;font-size:13px;margin-bottom:14px;line-height:1.5}
  @media(max-width:720px){.grid{grid-template-columns:1fr}.fld.full{grid-column:auto}.m-row{grid-template-columns:minmax(100px,1.4fr) 1.4fr 48px}}
.toolbar>div:last-child{flex-wrap:nowrap!important}
#filterDup{width:150px!important;min-width:150px!important}
#saveStatus{display:none}
.toolbar .import-menu{top:calc(100% + 8px);bottom:auto}
.bool-choice{cursor:pointer;user-select:none}.bool-choice.selected-true{background:#d4edda;border-color:#7bc496;color:#0d5e2e;font-weight:700}.bool-choice.selected-false{background:#fdecea;border-color:#e0857c;color:#b13e3e;font-weight:700}
/* ========== 手机/窄屏管理页 ========== */
@media (max-width: 760px) {
  body { padding: 10px; }
  .app { padding: 16px 14px; border-radius: 18px; }
  h1 { font-size: 21px; gap: 8px; }
  .subhead { font-size: 12.5px; padding: 8px 12px; margin-bottom: 14px; }

  .toolbar { display: block; margin-bottom: 14px; }
  .toolbar > div { width: 100%; }
  .toolbar > div:last-child { flex-wrap: wrap !important; }
  .btn-group { display: flex; flex-wrap: wrap; gap: 8px; }
  .btn-group button {
    flex: 1 1 calc(50% - 8px);
    justify-content: center;
    min-height: 42px;
    padding: 9px 10px;
    font-size: 13px;
  }
  .search-box { min-width: 0; width: 100%; margin-bottom: 10px; }
  .search-box input { font-size: 16px; }
  .stats { white-space: normal; display: inline-block; margin-top: 8px; line-height: 1.6; }

  .filters { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
  .filters select { width: 100% !important; min-width: 0 !important; }
  #filterDup { width: 100% !important; min-width: 0 !important; }
  .filters button { grid-column: 1 / -1; width: 100%; }

  .table-container {
    overflow: visible;
    max-height: none;
    border: 0;
    background: transparent;
    box-shadow: none;
    border-radius: 0;
  }
  table {
    min-width: 0;
    width: 100%;
    table-layout: auto;
    border-collapse: separate;
    border-spacing: 0 10px;
  }
  colgroup { display: none; }
  thead { display: block; }
  thead tr {
    display: flex;
    align-items: center;
    background: #e8f0f7;
    border-radius: 12px;
    padding: 10px 12px;
  }
  thead th { display: none; }
  thead th:first-child { width: auto !important;
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 0;
    background: none;
    border: 0;
    position: static;
    font-size: 13px;
    color: #1b4c65;
  }
  thead th:first-child::after {
    content: "全选";
    font-size: 13px;
    color: #1b4c65;
    font-weight: 600;
    text-transform: none;
  }

  tbody { display: block; }
  tbody tr {
    position: relative;
    display: block;
    background: #fff;
    border: 1px solid #d8e4ed;
    border-radius: 14px;
    padding: 12px;
    margin: 0 0 10px;
    box-shadow: 0 3px 10px rgba(0, 20, 30, .05);
  }
  tbody tr:hover { background: #fff; }
  tbody tr.row-bad { background: #fff5f4; border-color: #f1b5b0; }
  tbody td {
    display: flex;
    align-items: flex-start;
    gap: 10px;
    width: auto;
    max-width: none !important;
    padding: 5px 0;
    border: 0;
    font-size: 13px;
    line-height: 1.5;
    word-break: break-word;
  }
  tbody td::before {
    flex: 0 0 58px;
    color: #6b8a9e;
    font-size: 11.5px;
    font-weight: 600;
    line-height: 1.6;
  }
  tbody td:nth-child(1) {
    position: absolute;
    top: 12px;
    left: 12px;
    display: block;
    padding: 0;
    z-index: 2;
  }
  tbody td:nth-child(1)::before { content: none; }
  tbody td:nth-child(2) { padding-left: 28px; font-weight: 600; }
  tbody td:nth-child(2)::before { content: "ID"; }
  tbody td:nth-child(3)::before { content: "学科"; }
  tbody td:nth-child(4)::before { content: "年级"; }
  tbody td:nth-child(5)::before { content: "版本"; }
  tbody td:nth-child(6)::before { content: "题型"; }
  tbody td:nth-child(7)::before { content: "单元"; }
  tbody td:nth-child(8)::before { content: "题目"; }
  tbody td:nth-child(9)::before { content: "选项"; }
  tbody td:nth-child(10)::before { content: "答案"; }
  tbody td:nth-child(11) {
    margin-top: 7px;
    padding-top: 9px;
    border-top: 1px dashed #e0eaf2;
  }
  tbody td:nth-child(11)::before { content: "操作"; }
  tbody td:nth-child(11) .acts { margin-left: auto; }

  tbody td:nth-child(8) { font-weight: 500; }
  .opts { max-width: none; gap: 5px; }
  .opt { max-width: 100%; white-space: normal; }
  .ans { max-width: none; white-space: normal; }
  .acts { white-space: normal; }
  .icon-btn { padding: 10px 12px; }

  .footer { display: block; }
  .imp-exp { display: grid; grid-template-columns: 1fr; gap: 8px; }
  .imp-exp button { width: 100%; justify-content: center; }
  .import-menu-wrap { width: 100%; }
  .import-menu {
    left: 0;
    right: 0;
    width: 100%;
    min-width: 0;
    top: calc(100% + 6px);
    bottom: auto;
  }

  .modal { padding: 10px; }
  .modal-box {
    width: 100%;
    max-width: none !important;
    max-height: 92vh;
    border-radius: 20px;
    padding: 18px 16px;
  }
  .grid { grid-template-columns: 1fr; }
  .fld.full { grid-column: auto; }
  .fld input, .fld select, .fld textarea { font-size: 16px; }
  .modal-acts {
    position: sticky;
    bottom: -18px;
    background: #fff;
    margin-top: 16px;
    padding: 12px 0 0;
    display: flex;
    gap: 8px;
  }
  .modal-acts button { flex: 1; justify-content: center; }

  .subj-row { flex-wrap: wrap; align-items: flex-start; padding: 10px 12px; }
  .subj-row-main { flex: 1 1 100%; }
  .subj-actions { width: 100%; justify-content: flex-end; }
  .subj-count { margin-left: 0; }

  .m-row { grid-template-columns: 1fr; gap: 4px; }
  .m-k { white-space: normal; }
  .toast { max-width: calc(100vw - 24px); bottom: 18px; }
}
</style>
</head>
<body>
<div class="app">
  <h1><i class="fas fa-pen-to-square" style="color:#1d6f9c"></i> 题库后台 · 编辑器</h1>
  <div class="subhead" id="subhead"><i class="fas fa-database"></i> 正在读取题库文件...</div>

  <div class="toolbar">
    <div class="btn-group">
      <button class="primary" id="addBtn" disabled><i class="fas fa-plus-circle"></i> 新增题目</button>
      <button id="delSelBtn" disabled><i class="fas fa-trash-alt"></i> 删除选中</button>
      <button id="subjectsBtn" disabled><i class="fas fa-tags"></i> 学科管理</button>
      <button id="masteryBtn" disabled><i class="fas fa-chart-simple"></i> 掌握度</button>
      <div class="import-menu-wrap">
        <button id="importBtn" title="导入题库"><i class="fas fa-file-import"></i> 导入 <i class="fas fa-caret-down" style="font-size:11px"></i></button>
        <div class="import-menu" id="importMenu">
          <button id="importExcelBtn"><i class="fas fa-file-excel"></i> 导入 Excel (.xlsx)</button>
          <button id="importJsonBtn"><i class="fas fa-file-code"></i> 导入 JSON (.json)</button>
        </div>
      </div>
      <div class="import-menu-wrap">
        <button id="exportMenuBtn" title="导出题库"><i class="fas fa-file-export"></i> 导出 <i class="fas fa-caret-down" style="font-size:11px"></i></button>
        <div class="import-menu" id="exportMenu">
          <button id="exportBtn"><i class="fas fa-file-excel"></i> 导出 Excel</button>
          <button id="exportJsonBtn"><i class="fas fa-file-code"></i> 导出 JSON</button>
        </div>
      </div>
      <input type="file" id="fileInput" accept=".xlsx" class="hidden">
      <input type="file" id="jsonFileInput" accept=".json,application/json" class="hidden">
    </div>
    <div style="display:flex;gap:14px;align-items:center;flex-wrap:wrap">
      <div class="filters">
        <select id="filterSubject"><option value="">全部学科</option></select>
        <select id="filterGrade"><option value="">全部年级</option></select>
        <select id="filterType"><option value="">全部题型</option></select>
        <select id="filterUnit"><option value="">全部单元</option></select>
        <select id="filterKnowledge"><option value="">全部知识点</option></select>
        <select id="filterDup"><option value="">全部（含重复）</option><option value="dup">仅疑似重复</option><option value="nodup">仅非重复</option></select>
        <button id="clearFiltersBtn" title="清空筛选"><i class="fas fa-filter-circle-xmark"></i></button>
      </div>
      <div class="search-box">
        <i class="fas fa-search"></i>
        <input type="text" id="searchInput" placeholder="搜索ID/学科/知识点/题目/选项/答案...">
      </div>
      <span class="stats" id="statsText">加载中...</span>
    </div>
  </div>

  <div class="table-container" id="tableBox">
    <div class="loading"><i class="fas fa-spinner fa-spin"></i> 正在加载题库...</div>
  </div>

  <div class="footer">
    <div class="status" id="saveStatus"><i class="fas fa-circle" style="color:#7f9eb3;font-size:8px"></i> 等待加载</div>
  </div>
</div>

<!-- 编辑题目弹窗 -->
<div class="modal" id="modal">
  <div class="modal-box">
    <h2 id="modalTitle"><i class="fas fa-edit"></i> 编辑题目</h2>
    <form id="form">
      <div class="grid">
        <div class="fld">
          <label>ID（唯一标识）</label>
          <input id="fId" placeholder="如 math_g5_q1">
          <div class="hint" id="idHint"><span class="auto">自动生成</span>，或手动填写</div>
        </div>
        <div class="fld"><label>学科</label><select id="fSubject"></select></div>
        <div class="fld"><label>年级</label><select id="fGrade"><option value="1">小学1年级</option><option value="2">小学2年级</option><option value="3">小学3年级</option><option value="4">小学4年级</option><option value="5">小学5年级</option><option value="6">小学6年级</option><option value="7">初一</option><option value="8">初二</option><option value="9">初三</option></select></div>
        <div class="fld"><label>版本</label><input id="fEdition" placeholder="人教版 / 荷兰小学（groep 7）"></div>
        <div class="fld"><label>单元</label><input id="fUnit" placeholder="小数乘法"></div>
        <div class="fld"><label>知识点</label><input id="fKnowledge" placeholder="小数乘小数"></div>
        <div class="fld"><label>题型</label>
          <select id="fType"><option value="choice">选择题</option><option value="bool">判断题</option></select>
        </div>
        <div class="fld"><label>难度（1-5）</label><input id="fDifficulty" type="number" min="1" max="5" value="1"></div>
        <div class="fld full"><label>题目</label><textarea id="fStem" required placeholder="题目内容"></textarea></div>
        <div class="fld full" id="optionsBlock">
          <label>选项（每行一个）</label>
          <div class="opt-list" id="optList"></div>
          <button type="button" id="addOptBtn" style="margin-top:6px;align-self:flex-start;padding:6px 12px;font-size:12.5px"><i class="fas fa-plus"></i> 添加选项</button>
        </div>
        <div class="fld full" id="boolHintBlock" style="display:none">
          <label>判断题选项（固定）</label>
          <div style="display:flex;gap:10px">
            <span class="opt bool-choice" id="boolTrue" style="padding:6px 14px;font-size:13px">正确</span>
            <span class="opt bool-choice" id="boolFalse" style="padding:6px 14px;font-size:13px">错误</span>
          </div>
        </div>
        <div class="fld" id="answerBlock">
          <label>答案 <span id="answerHint" style="color:#7f9eb3;font-weight:400"></span></label>
          <input id="fAnswer">
        </div>
        <div class="fld full"><label>解析</label><textarea id="fExplanation" placeholder="题目解析"></textarea></div>
      </div>
      <div class="modal-acts">
        <button type="button" id="cancelBtn">取消</button>
        <button type="submit" class="primary"><i class="fas fa-save"></i> 保存</button>
      </div>
    </form>
  </div>
</div>

<!-- 导入模式弹窗 -->
<div class="modal" id="importModal">
  <div class="modal-box" style="max-width:520px">
    <h2 id="importModalTitle"><i class="fas fa-file-import"></i> 导入</h2>
    <div style="font-size:14px;color:#2b5c76;line-height:1.7;margin-bottom:18px">请选择导入方式：</div>
    <div style="display:flex;flex-direction:column;gap:12px">
      <label style="display:flex;gap:10px;align-items:flex-start;padding:14px 16px;border:2px solid #cbdae6;border-radius:16px;cursor:pointer;transition:.15s">
        <input type="radio" name="importMode" value="new" checked style="margin-top:3px">
        <div>
          <div style="font-weight:600;color:#1e4a62">仅新增（推荐）</div>
          <div style="font-size:12.5px;color:#6b8a9e;margin-top:2px">只添加文件中的题目；新增题目会重新编排 ID（不沿用文件 ID）；重复题目自动跳过</div>
        </div>
      </label>
      <label style="display:flex;gap:10px;align-items:flex-start;padding:14px 16px;border:2px solid #cbdae6;border-radius:16px;cursor:pointer;transition:.15s">
        <input type="radio" name="importMode" value="update" style="margin-top:3px">
        <div>
          <div style="font-weight:600;color:#1e4a62">新增 + 更新</div>
          <div style="font-size:12.5px;color:#6b8a9e;margin-top:2px">按文件 ID 匹配已有题目覆盖；新题重编排 ID；重复题目自动跳过</div>
        </div>
      </label>
    </div>
    <div id="importFileName" style="font-size:12.5px;color:#54738a;margin-top:14px;background:#f0f7fc;padding:8px 12px;border-radius:10px;word-break:break-all"></div>
    <div class="modal-acts">
      <button type="button" id="importCancelBtn">取消</button>
      <button type="button" class="primary" id="importConfirmBtn"><i class="fas fa-check"></i> 开始导入</button>
    </div>
  </div>
</div>

<!-- 掌握度弹窗 -->
<div class="modal" id="masteryModal">
  <div class="modal-box" style="max-width:900px">
    <h2><i class="fas fa-chart-simple"></i> 掌握度数据
      <span style="margin-left:auto;font-size:12px;font-weight:400;color:#7f9eb3;word-break:break-all" id="masteryPath"></span>
    </h2>
    <div style="display:flex;gap:10px;flex-wrap:wrap;margin-bottom:16px">
      <button id="masteryRefreshBtn" type="button" style="padding:7px 14px;font-size:13px"><i class="fas fa-rotate"></i> 刷新</button>
      <button id="masteryResetAllBtn" type="button" class="danger" style="padding:7px 14px;font-size:13px"><i class="fas fa-trash-can"></i> 清空全部</button>
    </div>
    <div id="masteryBody" style="min-height:120px"></div>
    <div class="modal-acts"><button type="button" id="masteryCloseBtn">关闭</button></div>
  </div>
</div>

<!-- 学科管理弹窗 -->
<div class="modal" id="subjectsModal">
  <div class="modal-box" style="max-width:820px">
    <h2><i class="fas fa-tags"></i> 学科管理</h2>
    <div class="warn" id="subjectsWarn" style="display:none"></div>
    <div style="display:flex;gap:10px;margin-bottom:16px;flex-wrap:wrap">
      <button id="subjAddBtn" type="button" class="primary" style="padding:8px 16px;font-size:13px"><i class="fas fa-plus"></i> 新增学科</button>
      <button id="subjRefreshBtn" type="button" style="padding:8px 16px;font-size:13px"><i class="fas fa-rotate"></i> 刷新</button>
    </div>
    <div id="subjList" class="subj-list"></div>
    <div class="modal-acts"><button type="button" id="subjectsCloseBtn">关闭</button></div>
  </div>
</div>

<!-- 学科编辑弹窗 -->
<div class="modal" id="subjectEditModal">
  <div class="modal-box" style="max-width:480px">
    <h2 id="subjectEditTitle"><i class="fas fa-tags"></i> 新增学科</h2>
    <form id="subjectForm">
      <div class="grid" style="grid-template-columns:1fr">
        <div class="fld"><label>学科名称</label><input id="sfName" required placeholder="如 数学"></div>
        <div class="fld">
          <label>ID 缩写词（小写字母/数字/下划线，字母开头）</label>
          <input id="sfPrefix" required placeholder="如 math" pattern="[a-z][a-z0-9_]*">
          <div class="hint">用于自动生成题目 ID，如 <code>math_g5_q1</code></div>
        </div>
      </div>
      <div class="warn" id="subjectEditWarn" style="display:none;margin-top:14px"></div>
      <div class="modal-acts">
        <button type="button" id="subjectEditCancelBtn">取消</button>
        <button type="submit" class="primary"><i class="fas fa-save"></i> 保存</button>
      </div>
    </form>
  </div>
</div>

<div class="toast" id="toast"></div>
"""


# ---------------- HTML（后半：JS） ----------------
ADMIN_HTML_PART2 = r"""<script>
(function(){
  let data = {meta:{}, subjects:[], questions:[]};
  let filtered = [];
  let selected = new Set();
  let editingId = null;
  let idManuallyEdited = false;
  let bankPath = "";
  let pendingImportFile = null;
  let pendingImportType = null;
  let editingSubjectOldName = null;
  let filters = {subject:'', grade:'', type:'', unit:'', knowledge:'', dup:''};

  const $ = id => document.getElementById(id);
  const tableBox = $('tableBox'), statsText = $('statsText'), subhead = $('subhead');
  const searchInput = $('searchInput'), addBtn = $('addBtn'), delSelBtn = $('delSelBtn');
  const saveStatus = $('saveStatus'), toastEl = $('toast');
  const modal = $('modal'), modalTitle = $('modalTitle'), form = $('form');
  const optList = $('optList');
  const importModal = $('importModal');
  const importModalTitle = $('importModalTitle');
  const masteryModal = $('masteryModal');
  const masteryBody = $('masteryBody');
  const masteryPath = $('masteryPath');
  const masteryBtn = $('masteryBtn');
  const subjectsBtn = $('subjectsBtn');
  const subjectsModal = $('subjectsModal');
  const subjList = $('subjList');
  const subjectEditModal = $('subjectEditModal');
  const subjectForm = $('subjectForm');
  const filterSubject = $('filterSubject');
  const filterGrade = $('filterGrade');
  const filterType = $('filterType');
  const filterUnit = $('filterUnit');
  const filterKnowledge = $('filterKnowledge');
  const filterDup = $('filterDup');
  const clearFiltersBtn = $('clearFiltersBtn');
  const importMenu = $('importMenu');
  const fileInput = $('fileInput');
  const jsonFileInput = $('jsonFileInput');
  const TYPE_LABEL = {choice: '选择题', bool: '判断题'};

  function esc(s){return String(s==null?'':s).replace(/[&<>"']/g,m=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[m]));}
  function escAttr(s){return String(s==null?'':s).replace(/"/g,'&quot;');}
  function toast(msg, isErr){
    toastEl.textContent = msg;
    toastEl.style.background = isErr ? '#b13e3e' : '#1d4c63';
    toastEl.classList.add('show');
    clearTimeout(toast._t);
    toast._t = setTimeout(()=>toastEl.classList.remove('show'), 3600);
  }
  function setStatus(state, text){
    const c = {saving:'#e6a23c', saved:'#67c23a', error:'#f56c6c', idle:'#7f9eb3'}[state] || '#7f9eb3';
    const ico = {saving:'fa-spinner fa-spin', saved:'fa-check-circle', error:'fa-exclamation-circle', idle:'fa-circle'}[state] || 'fa-circle';
    const sz = state === 'idle' ? '8px' : '14px';
    saveStatus.innerHTML = `<i class="fas ${ico}" style="color:${c};font-size:${sz}"></i> ${esc(text)}`;
  }

  function subjectByName(name){ return (data.subjects || []).find(s=>s.name===name); }
  function subjectPrefix(name){
    const s = subjectByName(name);
    return s ? s.prefix : (name || 'q').toLowerCase().replace(/[^a-z0-9]/g,'') || 'q';
  }
  function subjectCount(name){ return data.questions.filter(q=>q.subject===name).length; }
  function rebuildSubjectSelect(){
    const sel = $('fSubject'); sel.innerHTML = '';
    const list = data.subjects && data.subjects.length ? data.subjects : [{name:'数学', prefix:'math'}];
    list.forEach(s=>{
      const opt = document.createElement('option');
      opt.value = s.name; opt.textContent = s.name; sel.appendChild(opt);
    });
  }

  function normText(s){ return String(s==null?'':s).replace(/\s+/g,' ').trim(); }
  function dupKeyOf(q){
    const subject = normText(q.subject);
    const stem = normText(q.stem);
    const type = (q.type || 'choice').trim();
    if(type === 'bool'){
      return subject + '||' + stem + '||<BOOL>';
    }

    const opts = (q.options||[]).map(normText).filter(Boolean).sort();
    return subject + '||' + stem + '||' + opts.join('|');
  }

  function saveDupKey(q){
    return String(q.grade == null ? 0 : q.grade) + '||' + dupKeyOf(q);
  }

  function answerProblem(q){
    const type = q.type || 'choice';
    const ans = String(q.answer == null ? '' : q.answer).trim();
    const opts = (q.options || []).map(o=>String(o).trim());
    if(type === 'bool'){
      if(ans !== '正确' && ans !== '错误') return '判断题答案只能是「正确」或「错误」';
      return null;
    }
    if(type === 'choice' || type === '' || type === undefined){
      if(opts.length === 0) return '没有选项';
      if(!ans) return '答案为空';
      if(!opts.includes(ans)) return `答案「${ans}」不在选项中`;
      return null;
    }
    return null;
  }

  function fillFilterSelect(sel, values, placeholder, currentVal, labelFn){
    sel.innerHTML = '';
    const opt0 = document.createElement('option'); opt0.value = ''; opt0.textContent = placeholder; sel.appendChild(opt0);
    values.forEach(v=>{
      const o = document.createElement('option');
      o.value = String(v);
      o.textContent = labelFn ? labelFn(v) : String(v);
      if(String(v) === String(currentVal)) o.selected = true;
      sel.appendChild(o);
    });
    if(currentVal !== '' && !values.some(v=>String(v)===String(currentVal))) sel.value = '';
    if(sel.value) sel.classList.add('active'); else sel.classList.remove('active');
  }

  function rebuildFilterOptions(){
    const subjSet = new Set();
    (data.subjects || []).forEach(s=>subjSet.add(s.name));
    data.questions.forEach(q=>{ if(q.subject) subjSet.add(q.subject); });
    fillFilterSelect(filterSubject, Array.from(subjSet), '全部学科', filters.subject);
    if(filterSubject.value !== filters.subject) filters.subject = filterSubject.value;

    const gradeSet = new Set();
    data.questions.forEach(q=>{ if(q.grade !== undefined && q.grade !== null) gradeSet.add(q.grade); });
    fillFilterSelect(filterGrade, Array.from(gradeSet).sort((a,b)=>Number(a)-Number(b)), '全部年级', filters.grade);
    if(filterGrade.value !== filters.grade) filters.grade = filterGrade.value;

    const typeSet = new Set(['choice', 'bool']);
    data.questions.forEach(q=>{ if(q.type) typeSet.add(q.type); });
    fillFilterSelect(filterType, Array.from(typeSet), '全部题型', filters.type, v => TYPE_LABEL[v] || v);
    if(filterType.value !== filters.type) filters.type = filterType.value;

    const unitSet = new Set();
    data.questions.forEach(q=>{ if(q.unit) unitSet.add(q.unit); });
    fillFilterSelect(filterUnit, Array.from(unitSet).sort((a,b)=>String(a).localeCompare(String(b),'zh')), '全部单元', filters.unit);
    if(filterUnit.value !== filters.unit) filters.unit = filterUnit.value;

    const knSet = new Set();
    data.questions.forEach(q=>{ if(q.knowledge) knSet.add(q.knowledge); });
    fillFilterSelect(filterKnowledge, Array.from(knSet).sort((a,b)=>String(a).localeCompare(String(b),'zh')), '全部知识点', filters.knowledge);
    if(filterKnowledge.value !== filters.knowledge) filters.knowledge = filterKnowledge.value;

    filterDup.value = filters.dup;
    filterDup.classList.toggle('active', !!filters.dup);
  }

  function genAutoId(subject, grade){
    const pre = subjectPrefix(subject) + '_g' + (grade||0) + '_';
    let maxN = 0;
    const re = new RegExp('^' + pre.replace(/[.*+?^${}()|[\]\\]/g,'\\$&') + '(\\d+)$');
    data.questions.forEach(q=>{
      const m = String(q.id||'').match(re);
      if(m){ const n = parseInt(m[1],10); if(n>maxN) maxN=n; }
    });
    let cand = pre + 'q' + (maxN+1);
    let tryN = maxN+1;
    while(data.questions.some(q=>q.id===cand)){ tryN+=1; cand = pre+'q'+tryN; }
    return cand;
  }

  async function persist(){
    setStatus('saving','保存中...');
    try{
      const r = await fetch('/api/save', {
        method:'POST', headers:{'Content-Type':'application/json'},
        body: JSON.stringify(data)
      });
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      setStatus('saved','已保存到 questions.json');
      return true;
    }catch(e){
      setStatus('error','保存失败: '+e.message);
      toast('保存失败: '+e.message, true);
      return false;
    }
  }

  function render(){
    const kw = searchInput.value.trim().toLowerCase();
    const keyCount = {};
    data.questions.forEach(q=>{
      const k = dupKeyOf(q);
      if(k) keyCount[k] = (keyCount[k]||0) + 1;
    });
    const isDupQ = q => (keyCount[dupKeyOf(q)]||0) > 1;

    filtered = data.questions.filter(q=>{
      if(filters.subject && q.subject !== filters.subject) return false;
      if(filters.grade !== '' && String(q.grade) !== String(filters.grade)) return false;
      if(filters.type && (q.type||'choice') !== filters.type) return false;
      if(filters.unit && q.unit !== filters.unit) return false;
      if(filters.knowledge && q.knowledge !== filters.knowledge) return false;
      if(filters.dup === 'dup' && !isDupQ(q)) return false;
      if(filters.dup === 'nodup' && isDupQ(q)) return false;
      if(!kw) return true;
      const hay = [q.id,q.subject,q.grade,q.edition,q.unit,q.knowledge,q.stem,q.answer,q.explanation||'',
                   q.type||'', ...(q.options||[])].join(' ').toLowerCase();
      return hay.includes(kw);
    });

    // 仅「仅疑似重复」模式：按 dupKey 把重复题目排列在一起
    if(filters.dup === 'dup' && filtered.length > 1){
      const firstIdx = {};
      data.questions.forEach((q, i) => {
        const k = dupKeyOf(q);
        if(!(k in firstIdx)) firstIdx[k] = i;
      });
      filtered = filtered.slice().sort((a, b) => {
        const ka = dupKeyOf(a), kb = dupKeyOf(b);
        const ia = firstIdx[ka] ?? 0, ib = firstIdx[kb] ?? 0;
        if(ia !== ib) return ia - ib;
        return ka.localeCompare(kb);
      });
    }

    const hasFilter = filters.subject || filters.grade !== '' || filters.type || filters.unit || filters.knowledge || filters.dup;

    let totalBad = 0;
    data.questions.forEach(q=>{ if(answerProblem(q)) totalBad++; });
    let totalDup = 0;
    Object.values(keyCount).forEach(c=>{ if(c>1) totalDup += c; });

    statsText.innerHTML = `共 ${data.questions.length} 题 · 显示 ${filtered.length} 题` +
      (hasFilter ? '（已筛选）' : '') +
      (totalBad > 0 ? `<span class="bad"><i class="fas fa-triangle-exclamation" style="margin-right:4px"></i>${totalBad} 道答案异常</span>` : '') +
      (totalDup > 0 ? `<span class="bad" style="background:#fff8e6;color:#8a6d1b;border-color:#f0d58c"><i class="fas fa-copy" style="margin-right:4px"></i>${totalDup} 道疑似重复</span>` : '');

    if(filtered.length === 0){
      tableBox.innerHTML = `<div class="empty"><i class="fas fa-inbox"></i> 没有匹配的题目${hasFilter ? '（试试清空筛选）' : ''}</div>`;
      return;
    }

    let h = `<table><colgroup><col style="width:34px"><col style="width:96px"><col style="width:64px"><col style="width:48px"><col style="width:84px"><col style="width:74px"><col style="width:130px"><col style="width:220px"><col style="width:130px"><col style="width:70px"><col style="width:84px"></colgroup><thead><tr>
      <th style="width:34px"><input type="checkbox" id="selAll"></th>
      <th>ID</th><th>学科</th><th>年级</th><th>版本</th><th>题型</th><th>单元 / 知识点</th><th>题目</th><th>选项</th><th>答案</th><th>操作</th>
    </tr></thead><tbody>`;

    filtered.forEach(q=>{
      const ck = selected.has(q.id) ? 'checked' : '';
      const opts = (q.options||[]).map(o=>`<span class="opt" title="${escAttr(o)}">${esc(o)}</span>`).join('');
      const prob = answerProblem(q);
      const isDup = isDupQ(q);
      const rowCls = prob ? 'row-bad' : '';
      const tForAns = q.type || 'choice'; const ansCls = (prob || (tForAns === 'bool' && q.answer === '错误')) ? 'ans ans-bad' : 'ans';
      const warnIcon = prob ? `<span class="warn-tag" title="${escAttr(prob)}"><i class="fas fa-triangle-exclamation"></i></span>` : '';
      const dupIcon = isDup ? `<span class="warn-tag" style="color:#8a6d1b" title="与其他题目内容重复"><i class="fas fa-copy"></i></span>` : '';
      const ansTitle = prob ? prob : (q.answer || '');
      const t = q.type || 'choice';
      const typeCls = t === 'bool' ? 'badge type type-bool' : 'badge type';
      const typeText = TYPE_LABEL[t] || t;
      h += `<tr data-id="${escAttr(q.id)}" class="${rowCls}">
        <td><input type="checkbox" class="rowCk" data-id="${escAttr(q.id)}" ${ck}></td>
        <td><span class="code">${esc(q.id)}</span></td>
        <td><span class="badge sub">${esc(q.subject)}</span></td>
        <td><span class="badge grade">${esc(q.grade)}</span></td>
        <td>${esc(q.edition || "")}</td>
        <td><span class="${typeCls}">${esc(typeText)}</span></td>
        <td style="max-width:170px">
          <div style="font-weight:500">${esc(q.unit||'-')}</div>
          <div style="font-size:12px;color:#5f7d91">${esc(q.knowledge||'')}</div>
        </td>
        <td style="max-width:300px">${esc(q.stem)}</td>
        <td><div class="opts">${opts || '<span style="color:#9ab0c0">—</span>'}</div></td>
        <td>${warnIcon}${dupIcon}<span class="${ansCls}" title="${escAttr(ansTitle)}">${esc(q.answer)}</span></td>
        <td><div class="acts">
          <button class="icon-btn editBtn" data-id="${escAttr(q.id)}" title="编辑"><i class="fas fa-pen"></i></button>
          <button class="icon-btn danger delBtn" data-id="${escAttr(q.id)}" title="删除"><i class="fas fa-trash"></i></button>
        </div></td>
      </tr>`;
    });
    h += `</tbody></table>`;
    tableBox.innerHTML = h;

    const selAll = $('selAll');
    const allCk = document.querySelectorAll('.rowCk');
    if(selAll && allCk.length){
      selAll.checked = Array.from(allCk).every(c=>c.checked);
      selAll.addEventListener('change', e=>{
        allCk.forEach(c=>{
          c.checked = e.target.checked;
          const id = c.dataset.id;
          if(e.target.checked) selected.add(id); else selected.delete(id);
        });
        updateDelBtn();
      });
    }
    allCk.forEach(c=>c.addEventListener('change', e=>{
      const id = e.target.dataset.id;
      if(e.target.checked) selected.add(id); else selected.delete(id);
      if(selAll) selAll.checked = Array.from(allCk).every(c=>c.checked);
      updateDelBtn();
    }));
    document.querySelectorAll('.editBtn').forEach(b=>b.addEventListener('click',()=>openEdit(b.dataset.id)));
    document.querySelectorAll('.delBtn').forEach(b=>b.addEventListener('click',()=>delOne(b.dataset.id)));
    updateDelBtn();
  }

  function updateDelBtn(){
    delSelBtn.disabled = selected.size === 0;
    delSelBtn.innerHTML = `<i class="fas fa-trash-alt"></i> 删除选中${selected.size ? ' ('+selected.size+')' : ''}`;
  }

  function addOptRow(v=''){
    const r = document.createElement('div');
    r.className = 'opt-row';
    r.innerHTML = `<input type="text" value="${escAttr(v)}" placeholder="选项内容">
      <button type="button" class="icon-btn danger" title="移除"><i class="fas fa-times"></i></button>`;
    r.querySelector('button').addEventListener('click',()=>r.remove());
    optList.appendChild(r);
  }
  function getOpts(){
    return Array.from(optList.querySelectorAll('input')).map(i=>i.value.trim()).filter(Boolean);
  }

  function updateBoolHighlight(){
    const v = $('fAnswer').value.trim();
    const t = $('boolTrue'), f = $('boolFalse');
    if(t) t.classList.toggle('selected-true', v === '正确');
    if(f) f.classList.toggle('selected-false', v === '错误');
  }
  function setBoolAnswer(v){
    $('fAnswer').value = v;
    updateBoolHighlight();
    checkAnswerValidity();
  }
  function applyTypeUI(){
    const isBool = $('fType').value === 'bool';
    $('optionsBlock').style.display = isBool ? 'none' : '';
    $('boolHintBlock').style.display = isBool ? '' : 'none';
    $('answerBlock').style.display = isBool ? 'none' : '';
    $('answerHint').textContent = isBool ? '（只能填「正确」或「错误」）' : '（必须是选项之一）';
    if(isBool){
      optList.innerHTML = '';
      const a = $('fAnswer').value.trim();
      if(a !== '正确' && a !== '错误') $('fAnswer').value = '';
    }
    updateBoolHighlight();
    checkAnswerValidity();
  }

  function checkAnswerValidity(){
    const type = $('fType').value;
    const ans = $('fAnswer').value.trim();
    const input = $('fAnswer');
    let bad = false;
    if(!ans){ bad = false; }
    else if(type === 'bool'){ bad = (ans !== '正确' && ans !== '错误'); }
    else { const opts = getOpts(); bad = opts.length > 0 && !opts.includes(ans); }
    input.classList.toggle('bad-input', bad);
  }

  function resetForm(){
    $('fId').value='';
    const firstSubj = (data.subjects && data.subjects[0]) ? data.subjects[0].name : '数学';
    $('fSubject').value = firstSubj;
    $('fGrade').value=5;
    $('fEdition').value=''; $('fUnit').value=''; $('fKnowledge').value='';
    $('fType').value='choice'; $('fDifficulty').value=1;
    $('fStem').value=''; $('fAnswer').value=''; $('fExplanation').value='';
    optList.innerHTML=''; addOptRow(''); addOptRow('');
    idManuallyEdited = false;
    applyTypeUI();
  }
  function openAdd(){
    editingId = null;
    modalTitle.innerHTML = '<i class="fas fa-plus-circle"></i> 新增题目';
    rebuildSubjectSelect(); resetForm();
    $('fId').value = '';
    $('idHint').innerHTML = '<span class="auto">自动生成</span>，或手动填写';
    modal.classList.add('active'); $('fStem').focus();
  }
  function openEdit(id){
    const q = data.questions.find(x=>x.id===id);
    if(!q) return;
    editingId = id; idManuallyEdited = true;
    rebuildSubjectSelect();
    modalTitle.innerHTML = '<i class="fas fa-edit"></i> 编辑题目';
    $('fId').value=q.id;
    if(!subjectByName(q.subject)){
      const opt = document.createElement('option');
      opt.value = q.subject; opt.textContent = q.subject + '（未在学科表）';
      $('fSubject').appendChild(opt);
    }
    $('fSubject').value=q.subject||'数学';
    $('fGrade').value=q.grade||5; $('fEdition').value=q.edition||'';
    $('fUnit').value=q.unit||''; $('fKnowledge').value=q.knowledge||'';
    $('fType').value=q.type||'choice'; $('fDifficulty').value=q.difficulty||1;
    $('fStem').value=q.stem||''; $('fAnswer').value=q.answer||'';
    $('fExplanation').value=q.explanation||'';
    $('idHint').innerHTML = '正在编辑已有题目，修改不可与其他ID重复';
    optList.innerHTML='';
    const os = q.options||[];
    if(os.length===0){ addOptRow(''); addOptRow(''); } else os.forEach(o=>addOptRow(o));
    modal.classList.add('active'); applyTypeUI();
  }
  function closeModal(){ modal.classList.remove('active'); editingId=null; }

  async function onSubmit(e){
    e.preventDefault();
    const subjectValue = $('fSubject').value;
    if(!subjectValue){ toast('请选择学科', true); $('fSubject').focus(); return; }
    let id = $('fId').value.trim();
    if(editingId && !id){ toast('ID 不能为空', true); $('fId').focus(); return; }
    if(!id) id = genAutoId($('fSubject').value, Number($('fGrade').value)||0);
    if(!editingId && data.questions.some(q=>q.id===id)){ toast('ID 已存在', true); return; }
    if(editingId && editingId!==id && data.questions.some(q=>q.id===id)){ toast('新 ID 与已有题目冲突', true); return; }

    const type = $('fType').value;
    const answer = $('fAnswer').value.trim();
    let options;
    if(type === 'bool'){
      options = ['正确', '错误'];
      if(answer !== '正确' && answer !== '错误'){
        toast('判断题答案只能是「正确」或「错误」', true);
        $('fAnswer').focus(); checkAnswerValidity(); return;
      }
    } else {
      options = getOpts();
      if(options.length < 2){ toast('选择题至少需要两个选项', true); return; }
      if(!answer){ toast('答案不能为空', true); $('fAnswer').focus(); return; }
      if(!options.includes(answer)){
        toast('答案必须是选项之一：' + options.join(' / '), true);
        $('fAnswer').focus(); checkAnswerValidity(); return;
      }
    }

    const obj = {
      id, subject: $('fSubject').value, grade: Number($('fGrade').value)||0,
      edition: $('fEdition').value.trim(), unit: $('fUnit').value.trim(),
      knowledge: $('fKnowledge').value.trim(), type,
      difficulty: Number($('fDifficulty').value)||1,
      stem: $('fStem').value.trim(), options, answer,
      explanation: $('fExplanation').value.trim()
    };

    const newKey = saveDupKey(obj);
    let dupId = null;
    for(const q of data.questions){
      if(editingId && q.id === editingId) continue;
      if(saveDupKey(q) === newKey){ dupId = q.id; break; }
    }
    if(dupId){
      toast('题目内容与已有题目 ' + dupId + ' 重复（学科/题目/选项相同）', true);
      return;
    }

    if(editingId){
      const i = data.questions.findIndex(q=>q.id===editingId);
      if(i>=0) data.questions[i] = obj;
      if(editingId !== id) selected.delete(editingId);
    } else {
      data.questions.push(obj);
    }
    const wasEdit = !!editingId;
    const ok = await persist();
    if(ok){ closeModal(); rebuildFilterOptions(); render(); toast(wasEdit?'已更新题目':'已新增题目'); }
  }

  async function delOne(id){
    if(!confirm('确定删除题目 '+id+' 吗？')) return;
    data.questions = data.questions.filter(q=>q.id!==id); selected.delete(id);
    const ok = await persist();
    if(ok){ rebuildFilterOptions(); render(); toast('已删除题目'); }
  }
  async function delSelected(){
    if(selected.size===0) return;
    const n = selected.size;
    if(!confirm('确定删除选中的 '+n+' 道题目吗？')) return;
    data.questions = data.questions.filter(q=>!selected.has(q.id)); selected.clear();
    const ok = await persist();
    if(ok){ rebuildFilterOptions(); render(); toast('已删除 '+n+' 道题目'); }
  }

  function exportExcel(){ window.location.href = '/api/export.xlsx'; toast('正在生成 Excel 下载...'); }
  function exportJson(){ window.location.href = '/api/export.json'; toast('正在生成 JSON 下载...'); }

  function toggleImportMenu(show){
    if(show === undefined) importMenu.classList.toggle('show');
    else if(show) importMenu.classList.add('show');
    else importMenu.classList.remove('show');
  }
  $('importBtn').addEventListener('click', e=>{ e.stopPropagation(); toggleImportMenu(); });
  const exportMenu = $('exportMenu');
  $('exportMenuBtn').addEventListener('click', e=>{ e.stopPropagation(); exportMenu.classList.toggle('show'); });
  document.addEventListener('click', e=>{ if(!exportMenu.contains(e.target) && e.target.id !== 'exportMenuBtn') exportMenu.classList.remove('show'); });

  document.addEventListener('click', e=>{
    if(!importMenu.contains(e.target) && e.target.id !== 'importBtn') toggleImportMenu(false);
  });

  $('importExcelBtn').addEventListener('click', ()=>{
    toggleImportMenu(false);
    pendingImportType = 'xlsx';
    fileInput.value = ''; fileInput.click();
  });
  $('importJsonBtn').addEventListener('click', ()=>{
    toggleImportMenu(false);
    pendingImportType = 'json';
    jsonFileInput.value = ''; jsonFileInput.click();
  });

  function onXlsxPicked(e){
    const f = e.target.files[0]; fileInput.value = '';
    if(!f) return;
    if(!/\.xlsx$/i.test(f.name)){ toast('请选择 .xlsx 文件', true); return; }
    pendingImportFile = f;
    importModalTitle.innerHTML = '<i class="fas fa-file-excel" style="color:#1d6f9c"></i> 导入 Excel';
    $('importFileName').textContent = '已选择：' + f.name + '（' + (f.size/1024).toFixed(1) + ' KB）';
    document.querySelector('input[name="importMode"][value="new"]').checked = true;
    importModal.classList.add('active');
  }
  function onJsonPicked(e){
    const f = e.target.files[0]; jsonFileInput.value = '';
    if(!f) return;
    if(!/\.json$/i.test(f.name)){ toast('请选择 .json 文件', true); return; }
    pendingImportFile = f;
    importModalTitle.innerHTML = '<i class="fas fa-file-code" style="color:#1d6f9c"></i> 导入 JSON';
    $('importFileName').textContent = '已选择：' + f.name + '（' + (f.size/1024).toFixed(1) + ' KB）';
    document.querySelector('input[name="importMode"][value="new"]').checked = true;
    importModal.classList.add('active');
  }

  async function doImport(){
    if(!pendingImportFile){ toast('请选择 ' + (pendingImportType === 'json' ? 'JSON' : 'Excel') + ' 文件', true); return; }
    const mode = document.querySelector('input[name="importMode"]:checked').value;
    const updateExisting = mode === 'update';
    const file = pendingImportFile;
    const type = pendingImportType || 'xlsx';
    importModal.classList.remove('active');
    pendingImportFile = null;

    setStatus('saving','导入中...');
    try{
      const buf = await file.arrayBuffer();
      const path = type === 'json'
        ? ('/api/import.json' + (updateExisting ? '?update=1' : ''))
        : ('/api/import.xlsx' + (updateExisting ? '?update=1' : ''));
      const r = await fetch(path, {
        method:'POST',
        headers:{'Content-Type':'application/octet-stream'},
        body: buf
      });
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      await load(true);
      let parts = [`新增 ${j.added} 道`];
      if(updateExisting) parts.push(`更新 ${j.updated} 道`);
      if(j.skipped) parts.push(`跳过已存在 ${j.skipped} 道`);
      if(j.skipped_dup) parts.push(`跳过重复 ${j.skipped_dup} 道`);
      toast('导入完成：' + parts.join('，'));
    }catch(err){
      setStatus('error','导入失败');
      toast('导入失败: '+err.message, true);
    }
  }

  function masteryColor(v){ if(v>=0.8) return '#4caf7d'; if(v>=0.6) return '#8fbe4a'; if(v>=0.4) return '#e6b23c'; return '#e07a5f'; }
  async function openMastery(){ masteryModal.classList.add('active'); await loadMastery(); }
  async function loadMastery(){
    masteryBody.innerHTML = '<div class="m-empty"><i class="fas fa-spinner fa-spin"></i> 加载中...</div>';
    try{
      const r = await fetch('/api/mastery', {cache:'no-store'});
      const j = await r.json();
      if(!r.ok) throw new Error(j.error || ('HTTP '+r.status));
      masteryPath.textContent = j.path || '';
      renderMastery(j.mastery || {}, j.all_knowledge || [], j.stats || {}, j.today || '');
    }catch(e){
      masteryBody.innerHTML = `<div class="m-empty" style="color:#b13e3e"><i class="fas fa-exclamation-triangle"></i> 加载失败：${esc(e.message)}</div>`;
    }
  }
  function renderMastery(mastery, allKnowledge, stats, today){
    const kids = Object.keys(mastery).sort();
    if(kids.length === 0){
      masteryBody.innerHTML = '<div class="m-empty"><i class="fas fa-user-slash"></i> 暂无掌握度数据（孩子答题后自动生成）</div>';
      return;
    }
    const legend = `<div class="m-legend">
      <span><i style="background:#4caf7d"></i> 熟练 ≥80%</span>
      <span><i style="background:#8fbe4a"></i> 较好 60-79%</span>
      <span><i style="background:#e6b23c"></i> 一般 40-59%</span>
      <span><i style="background:#e07a5f"></i> 薄弱 &lt;40%</span>
      <span><i style="background:#e6eef5"></i> 未练习</span>
    </div>`;
    const knownSet = new Set(allKnowledge);
    Object.values(mastery).forEach(m=>Object.keys(m||{}).forEach(k=>knownSet.add(k)));
    const allKeys = Array.from(knownSet).sort();

    let h = legend;
    kids.forEach(cid=>{
      const m = mastery[cid] || {};
      const vals = Object.values(m).filter(v=>typeof v === 'number');
      const avg = vals.length ? vals.reduce((a,b)=>a+b,0)/vals.length : 0;
      const safeId = escAttr(cid);
      const st = ((stats[cid] || {})[today]) || null;
      const statLine = st
        ? `今日答题 ${st.answered || 0} 题 · 对 ${st.correct || 0} · 错 ${st.wrong || 0} · 锁屏 ${st.lock_rounds || 0} 轮 / 主动 ${st.practice_rounds || 0} 轮`
        : '今日暂无答题数据';
      h += `<details class="m-child">
        <summary class="m-child-head" style="cursor:pointer">
          <div>
            <div class="m-child-name"><span class="dot"></span>${esc(cid || '(空ID)')}</div>
            <div class="m-child-meta">已练习 ${vals.length} 个知识点 / 题库共 ${allKeys.length} 个<br>${statLine}</div>
          </div>
          <div style="display:flex;align-items:center;gap:10px">
            <span class="m-avg">平均 ${(avg*100).toFixed(0)}%</span>
            <div class="m-child-actions">
              <button class="icon-btn danger resetChildBtn" data-cid="${safeId}" title="清空该孩子掌握度"><i class="fas fa-trash-can"></i></button>
            </div>
          </div>
        </summary>
        <div class="m-list">`;
      allKeys.forEach(k=>{
        const v = typeof m[k] === 'number' ? m[k] : null;
        const pct = v == null ? 0 : Math.round(v*100);
        const color = v == null ? '#e6eef5' : masteryColor(v);
        const label = v == null ? `<span class="untrained">${esc(k)}（未练习）</span>` : esc(k);
        const valText = v == null ? '—' : pct + '%';
        h += `<div class="m-row">
          <div class="m-k" title="${escAttr(k)}">${label}</div>
          <div class="m-bar"><i style="width:${v==null?0:pct}%;background:${color}"></i></div>
          <div class="m-val" style="color:${v==null?'#a8bccb':'#1e4a62'}">${valText}</div>
        </div>`;
      });
      h += `</div></details>`;
    });
    masteryBody.innerHTML = h;
    document.querySelectorAll('.resetChildBtn').forEach(btn=>{
      btn.addEventListener('click', (e)=>{
        e.preventDefault(); e.stopPropagation();
        resetMasteryChild(btn.dataset.cid);
      });
    });
  }
  async function resetMasteryChild(cid){
    if(!confirm(`确定清空孩子「${cid}」的全部掌握度吗？此操作不可撤销。`)) return;
    try{
      const r = await fetch('/api/mastery/reset', {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({child_id: cid})});
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      toast('已清空该孩子掌握度'); await loadMastery();
    }catch(e){ toast('操作失败: '+e.message, true); }
  }
  async function resetMasteryAll(){
    if(!confirm('确定清空所有孩子的掌握度数据吗？此操作不可撤销！')) return;
    if(!confirm('再次确认：清空后所有答题记录将丢失。继续？')) return;
    try{
      const r = await fetch('/api/mastery/reset', {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({all: true})});
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      toast('已清空全部掌握度'); await loadMastery();
    }catch(e){ toast('操作失败: '+e.message, true); }
  }

  function openSubjects(){ subjectsModal.classList.add('active'); renderSubjects(); }
  function renderSubjects(){
    const list = data.subjects || [];
    if(list.length === 0){
      subjList.innerHTML = '<div class="m-empty"><i class="fas fa-tags"></i> 暂无学科，点击「新增学科」添加</div>';
      return;
    }
    let h = '';
    list.forEach(s=>{
      const cnt = subjectCount(s.name);
      h += `<div class="subj-row" data-name="${escAttr(s.name)}">
        <div class="subj-row-main">
          <div class="subj-name">${esc(s.name)}</div>
          <div class="subj-meta">缩写词：<span class="subj-prefix">${esc(s.prefix)}</span></div>
        </div>
        <div class="subj-count">${cnt} 题</div>
        <div class="subj-actions">
          <button class="icon-btn subjEditBtn" data-name="${escAttr(s.name)}" title="编辑"><i class="fas fa-pen"></i></button>
          <button class="icon-btn danger subjDelBtn" data-name="${escAttr(s.name)}" title="${cnt>0?'有题目，不可删除':'删除'}"><i class="fas fa-trash"></i></button>
        </div>
      </div>`;
    });
    subjList.innerHTML = h;
    document.querySelectorAll('.subjEditBtn').forEach(btn=>{
      btn.addEventListener('click', ()=>openSubjectEdit(btn.dataset.name));
    });
    document.querySelectorAll('.subjDelBtn').forEach(btn=>{
      btn.addEventListener('click', ()=>deleteSubject(btn.dataset.name));
    });
  }

  function openSubjectEdit(name){
    editingSubjectOldName = name || null;
    $('subjectEditWarn').style.display = 'none'; $('subjectEditWarn').textContent = '';
    if(name){
      const s = subjectByName(name);
      $('subjectEditTitle').innerHTML = '<i class="fas fa-pen"></i> 编辑学科';
      $('sfName').value = s ? s.name : name;
      $('sfPrefix').value = s ? s.prefix : '';
    } else {
      $('subjectEditTitle').innerHTML = '<i class="fas fa-plus"></i> 新增学科';
      $('sfName').value = ''; $('sfPrefix').value = '';
    }
    subjectEditModal.classList.add('active'); $('sfName').focus();
  }

  async function submitSubjectForm(e){
    e.preventDefault();
    const name = $('sfName').value.trim();
    const prefix = $('sfPrefix').value.trim().toLowerCase();
    if(!name){ toast('学科名称不能为空', true); $('sfName').focus(); return; }
    if(!/^[a-z][a-z0-9_]*$/.test(prefix)){ toast('缩写词只能包含小写字母、数字、下划线，且以字母开头', true); $('sfPrefix').focus(); return; }
    const warn = $('subjectEditWarn'); warn.style.display = 'none';
    if(editingSubjectOldName){
      const s = subjectByName(editingSubjectOldName);
      const oldPrefix = s ? s.prefix : '';
      const cnt = subjectCount(editingSubjectOldName);
      const msgs = [];
      if(name !== editingSubjectOldName && cnt > 0) msgs.push(`${cnt} 道题目的「学科」将改为「${name}」`);
      if(prefix !== oldPrefix && cnt > 0) msgs.push(`${cnt} 道题目的 ID 前缀将从「${oldPrefix}」改为「${prefix}」`);
      if(msgs.length && !confirm('此操作将同步修改已有题目：\n' + msgs.join('\n') + '\n\n继续？')) return;
    }
    try{
      setStatus('saving','提交中...');
      const payload = editingSubjectOldName
        ? {action:'update', old_name: editingSubjectOldName, subject: {name, prefix}}
        : {action:'add', subject: {name, prefix}};
      const r = await fetch('/api/subjects', {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify(payload)});
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      await load(true);
      subjectEditModal.classList.remove('active');
      renderSubjects();
      toast(editingSubjectOldName ? '学科已更新' : '学科已新增');
    }catch(err){
      setStatus('error','提交失败');
      warn.style.display = 'block'; warn.textContent = err.message;
      toast(err.message, true);
    }
  }

  async function deleteSubject(name){
    if(!confirm(`确定删除学科 ${name} 吗？`)) return;
    const cnt = subjectCount(name);
    if(cnt > 0){ toast(`学科「${name}」下仍有 ${cnt} 道题目，不能删除。请先删除或迁移这些题目。`, true); return; }
    try{
      setStatus('saving','删除中...');
      const r = await fetch('/api/subjects', {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({action:'delete', name})});
      const j = await r.json().catch(()=>({}));
      if(!r.ok || !j.ok) throw new Error(j.error || ('HTTP '+r.status));
      await load(true);
      renderSubjects();
      toast('学科已删除');
    }catch(err){
      setStatus('error','删除失败');
      toast('删除失败: '+err.message, true);
    }
  }

  async function load(silent){
    try{
      const r = await fetch('/api/questions', {cache:'no-store'});
      const j = await r.json();
      if(!r.ok) throw new Error(j.error || ('HTTP '+r.status));
      data = j.data;
      if(!data.meta) data.meta = {};
      if(!Array.isArray(data.subjects)) data.subjects = [];
      bankPath = j.path || '';
      subhead.innerHTML = `<i class="fas fa-database"></i> 题库文件：<code style="background:#fff;padding:1px 6px;border-radius:6px">${esc(bankPath)}</code> · ${data.questions.length} 题 · ${data.subjects.length} 学科 · 修改立即保存 · 已加载题库`;
      selected.clear();
      rebuildSubjectSelect();
      rebuildFilterOptions();
      render();
      addBtn.disabled = false; delSelBtn.disabled = true;
      masteryBtn.disabled = false; subjectsBtn.disabled = false;
      if(!silent) setStatus('saved','已加载题库');
    }catch(e){
      tableBox.innerHTML = `<div class="empty" style="color:#b13e3e"><i class="fas fa-exclamation-triangle"></i> 加载失败：${esc(e.message)}</div>`;
      setStatus('error','加载失败');
      toast('加载失败: '+e.message, true);
    }
  }

  addBtn.addEventListener('click', openAdd);
  delSelBtn.addEventListener('click', delSelected);
  form.addEventListener('submit', onSubmit);
  $('cancelBtn').addEventListener('click', closeModal);
  $('addOptBtn').addEventListener('click', ()=>{ addOptRow(''); checkAnswerValidity(); });
  modal.addEventListener('click', e=>{ if(e.target===modal) closeModal(); });
  searchInput.addEventListener('input', render);

  filterSubject.addEventListener('change', ()=>{ filters.subject = filterSubject.value; filterSubject.classList.toggle('active', !!filters.subject); render(); });
  filterGrade.addEventListener('change', ()=>{ filters.grade = filterGrade.value; filterGrade.classList.toggle('active', filters.grade !== ''); render(); });
  filterType.addEventListener('change', ()=>{ filters.type = filterType.value; filterType.classList.toggle('active', !!filters.type); render(); });
  filterUnit.addEventListener('change', ()=>{ filters.unit = filterUnit.value; filterUnit.classList.toggle('active', !!filters.unit); render(); });
  filterKnowledge.addEventListener('change', ()=>{ filters.knowledge = filterKnowledge.value; filterKnowledge.classList.toggle('active', !!filters.knowledge); render(); });
  filterDup.addEventListener('change', ()=>{ filters.dup = filterDup.value; filterDup.classList.toggle('active', !!filters.dup); render(); });
  clearFiltersBtn.addEventListener('click', ()=>{
    filters = {subject:'', grade:'', type:'', unit:'', knowledge:'', dup:''};
    filterSubject.value = ''; filterGrade.value = ''; filterType.value = '';
    filterUnit.value = ''; filterKnowledge.value = ''; filterDup.value = '';
    filterSubject.classList.remove('active'); filterGrade.classList.remove('active');
    filterType.classList.remove('active'); filterUnit.classList.remove('active');
    filterKnowledge.classList.remove('active'); filterDup.classList.remove('active');
    render();
  });

  exportJsonBtn.addEventListener('click', exportJson);
  exportBtn.addEventListener('click', exportExcel);
  fileInput.addEventListener('change', onXlsxPicked);
  jsonFileInput.addEventListener('change', onJsonPicked);
  $('importCancelBtn').addEventListener('click', ()=>{ importModal.classList.remove('active'); pendingImportFile = null; });
  $('importConfirmBtn').addEventListener('click', doImport);
  importModal.addEventListener('click', e=>{ if(e.target===importModal){ importModal.classList.remove('active'); pendingImportFile = null; } });

  masteryBtn.addEventListener('click', openMastery);
  $('masteryCloseBtn').addEventListener('click', ()=>masteryModal.classList.remove('active'));
  $('masteryRefreshBtn').addEventListener('click', loadMastery);
  $('masteryResetAllBtn').addEventListener('click', resetMasteryAll);
  masteryModal.addEventListener('click', e=>{ if(e.target===masteryModal) masteryModal.classList.remove('active'); });

  subjectsBtn.addEventListener('click', openSubjects);
  $('subjectsCloseBtn').addEventListener('click', ()=>subjectsModal.classList.remove('active'));
  $('subjAddBtn').addEventListener('click', ()=>openSubjectEdit(null));
  $('subjRefreshBtn').addEventListener('click', async ()=>{ await load(true); renderSubjects(); toast('已刷新'); });
  subjectsModal.addEventListener('click', e=>{ if(e.target===subjectsModal) subjectsModal.classList.remove('active'); });
  subjectForm.addEventListener('submit', submitSubjectForm);
  $('subjectEditCancelBtn').addEventListener('click', ()=>subjectEditModal.classList.remove('active'));
  subjectEditModal.addEventListener('click', e=>{ if(e.target===subjectEditModal) subjectEditModal.classList.remove('active'); });

  $('fAnswer').addEventListener('input', checkAnswerValidity);
  $('optList').addEventListener('input', checkAnswerValidity);
  $('fType').addEventListener('change', applyTypeUI);
  $('boolTrue').addEventListener('click', ()=>setBoolAnswer('正确'));
  $('boolFalse').addEventListener('click', ()=>setBoolAnswer('错误'));

  $('fId').addEventListener('input', () => {
    idManuallyEdited = true;

  });
  function refreshAutoId(){
    if(editingId) return;
    $('idHint').innerHTML = '<span class="auto">自动生成</span>，或手动填写';
  }
  $('fSubject').addEventListener('change', refreshAutoId);
  $('fGrade').addEventListener('input', refreshAutoId);

  load();
})();
</script>
</body>
</html>
"""

ADMIN_HTML = ADMIN_HTML_PART1 + ADMIN_HTML_PART2


# ---------------- HTTP 处理器 ----------------
class H(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args): pass

    def _send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers(); self.wfile.write(body)

    def _send_html(self, code, html: str):
        body = html.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers(); self.wfile.write(body)

    def _send_binary(self, code, body: bytes, content_type: str, filename: str = None):
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        if filename:
            self.send_header("Content-Disposition", f'attachment; filename="{filename}"')
        self.end_headers(); self.wfile.write(body)

    def do_GET(self):
        u = urlparse(self.path); p = u.path
        if p in ("/admin", "/admin/", "/admin.html"):
            return self._send_html(200, ADMIN_HTML)
        if p == "/api/questions":
            with BANK_LOCK:
                return self._send_json(200, {"ok": True, "path": BANK, "data": BANK_DATA})
        if p == "/api/subjects":
            with BANK_LOCK:
                subjects = json.loads(json.dumps(BANK_DATA.get("subjects", []), ensure_ascii=False))
                counts = {}
                for q in QUESTIONS:
                    s = q.get("subject", ""); counts[s] = counts.get(s, 0) + 1
            for s in subjects: s["count"] = counts.get(s["name"], 0)
            return self._send_json(200, {"ok": True, "subjects": subjects})
        if p == "/api/mastery":
            with BANK_LOCK:
                snapshot = json.loads(json.dumps(mastery, ensure_ascii=False))
                all_knowledge = sorted({q.get("knowledge", "") for q in QUESTIONS if q.get("knowledge")})
            stats = snapshot.pop("_stats", {})
            return self._send_json(200, {"ok": True, "mastery": snapshot,
                                         "stats": stats, "today": today_str(),
                                         "all_knowledge": all_knowledge, "path": MASTERY_FILE})

        if p == "/api/export.xlsx":
            if not HAS_OPENPYXL:
                return self._send_json(500, {"ok": False, "error": "缺少 openpyxl，请先执行：pip install openpyxl"})
            try:
                with BANK_LOCK:
                    snapshot = json.loads(json.dumps(BANK_DATA, ensure_ascii=False))
                blob = export_questions_to_xlsx(snapshot)
            except Exception as e:
                return self._send_json(500, {"ok": False, "error": str(e)})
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
                return self._send_json(400, {"error": "bad params"})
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
            return self._send_json(200, {"subjects": out})

        if p == "/api/next":
            q = parse_qs(u.query)
            def _first(name, default=""):
                vals = q.get(name)
                return vals[0] if vals else default
            try:
                child = _first("child_id", "")
                count = max(1, int(_first("count", "3")))
                grade = int(_first("grade", "0"))
                edition_raw = _first("edition", "")
                edition_match = _first("edition_match", "")
            except ValueError:
                return self._send_json(400, {"error": "bad params"})
            subjects = []
            seen_subjects = set()
            for key in ("subjects", "subject"):
                for raw in q.get(key, []):
                    for s in raw.split(","):
                        s = s.strip()
                        if s and s not in seen_subjects:
                            seen_subjects.add(s)
                            subjects.append(s)
            with BANK_LOCK:
                snapshot = list(QUESTIONS)
            # 严格按 年级 + 学科 + 版本 过滤；空结果不再回退整个题库
            pool = [x for x in snapshot if x.get("grade") == grade]
            if subjects:
                subject_set = set(subjects)
                pool = [x for x in pool if x.get("subject") in subject_set]
                # subjects 存在时，edition 支持逗号分隔、与 subjects 顺序对应；
                # 1 个版本应用到所有学科；不足的学科按任意版本；多余项忽略。
                editions = [e.strip() for e in edition_raw.split(",")] if edition_raw else []
                if editions:
                    subject_index = {s: i for i, s in enumerate(subjects)}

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

                    pool = [x for x in pool
                            if _edition_matches(x.get("edition", ""),
                                                _edition_for(x.get("subject", "")))]
            elif edition_raw:
                # 旧客户端未传 subjects：保持单个 edition 的精确过滤
                if edition_match == "prefix":
                    pool = [x for x in pool
                            if (x.get("edition", "") or "").startswith(edition_raw)]
                else:
                    pool = [x for x in pool if x.get("edition", edition_raw) == edition_raw]
            if not pool:
                return self._send_json(200, {"questions": []})
            m = mastery.get(child, {})

            def _sort_pool(items):
                return sorted(items, key=lambda x: (
                    m.get(x.get("knowledge", ""), 0.5), random.random()))

            if subjects:
                # 按学科配额：每个学科先取 1 题，再用剩余名额按弱项优先补足
                by_subject = {}
                for x in pool:
                    by_subject.setdefault(x.get("subject", ""), []).append(x)
                picked = []
                picked_ids = set()
                for subject in subjects:
                    if len(picked) >= count:
                        break
                    candidates = [x for x in by_subject.get(subject, [])
                                  if id(x) not in picked_ids]
                    if not candidates:
                        continue
                    chosen = _sort_pool(candidates)[0]
                    picked.append(chosen)
                    picked_ids.add(id(chosen))
                if len(picked) < count:
                    rest = [x for x in _sort_pool(pool) if id(x) not in picked_ids]
                    picked.extend(rest[:count - len(picked)])
            else:
                # 旧客户端未传 subjects：保持原来的弱项优先取题
                picked = _sort_pool(pool)[:count]

            # 选择题选项乱序（判断题保持原样）
            result = [_shuffle_options_for_output(x) for x in picked]
            return self._send_json(200, {"questions": result})
        return self._send_json(404, {"error": "not found"})

    def _merge_imported(self, imported, meta, subjects_hint, update_existing):
        new_data = _snapshot(); new_data = _ensure_subjects(new_data)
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
        for q in imported:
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

        added = 0; updated = 0; skipped = 0; skipped_dup = 0

        for q in imported:
            qid = q.get("id", "")
            if update_existing and qid and qid in existing_map:
                k = _import_dup_key(q)
                old_k = _import_dup_key(new_data["questions"][existing_map[qid]])
                other_keys = existing_keys - {old_k}
                if k in other_keys or k in file_keys:
                    skipped_dup += 1; continue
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

        if added == 0 and updated == 0:
            return {"ok": True, "added": 0, "updated": 0, "skipped": skipped,
                    "skipped_dup": skipped_dup,
                    "count": len(new_data["questions"]), "message": "没有可导入的新题目"}

        save_bank(new_data)
        return {"ok": True, "added": added, "updated": updated, "skipped": skipped,
                "skipped_dup": skipped_dup, "count": len(new_data["questions"])}

    def do_POST(self):
        u = urlparse(self.path); p = u.path

        if p == "/api/save":
            n = int(self.headers.get("Content-Length", 0) or 0)
            raw = self.rfile.read(n)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": "无效 JSON: " + str(e)})

            problems = []
            for q in (payload.get("questions") or []):
                qid = q.get("id", ""); qtype = q.get("type", "choice")
                ans = str(q.get("answer", "")).strip()
                opts = q.get("options") or []
                if qtype == "bool":
                    if ans not in ("正确", "错误"):
                        problems.append(f"{qid}: 判断题答案必须是「正确」或「错误」")
                elif qtype == "choice":
                    if not opts: problems.append(f"{qid}: 选择题没有选项")
                    elif ans not in [str(o).strip() for o in opts]:
                        problems.append(f"{qid}: 答案「{ans}」不在选项中")
            if problems:
                return self._send_json(400, {"ok": False,
                    "error": "答案校验失败：\n" + "\n".join(problems[:10]) + ("\n..." if len(problems) > 10 else "")})

            dups = _find_duplicates(payload.get("questions") or [])
            if dups:
                msgs = []
                for k, ids in list(dups.items())[:5]:
                    msgs.append(" · ".join(ids) + " 内容重复")
                extra = ("\n..." if len(dups) > 5 else "")
                return self._send_json(400, {"ok": False,
                    "error": "题目重复（学科/题目/选项相同）：\n" + "\n".join(msgs) + extra})

            try: save_bank(payload)
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": str(e)})
            return self._send_json(200, {"ok": True})

        if p == "/api/subjects":
            n = int(self.headers.get("Content-Length", 0) or 0)
            raw = self.rfile.read(n)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": "无效 JSON: " + str(e)})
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
                    return self._send_json(400, {"ok": False, "error": "未知 action: " + str(action)})
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": str(e)})

        if p == "/api/import.xlsx":
            if not HAS_OPENPYXL:
                return self._send_json(500, {"ok": False, "error": "缺少 openpyxl，请先执行：pip install openpyxl"})
            query = {k: v[0] for k, v in parse_qs(u.query).items()}
            update_existing = query.get("update", "0") in ("1", "true", "yes")
            n = int(self.headers.get("Content-Length", 0) or 0)
            raw = self.rfile.read(n)
            try:
                imported, meta, skipped_blank = parse_xlsx_to_questions(raw)
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": "解析 Excel 失败: " + str(e)})
            if not imported:
                return self._send_json(400, {"ok": False, "error": "Excel 中没有有效题目"})
            try:
                result = self._merge_imported(imported, meta, None, update_existing)
                result["skipped_blank_rows"] = skipped_blank
                return self._send_json(200, result)
            except Exception as e:
                return self._send_json(500, {"ok": False, "error": "写入题库失败: " + str(e)})

        if p == "/api/import.json":
            query = {k: v[0] for k, v in parse_qs(u.query).items()}
            update_existing = query.get("update", "0") in ("1", "true", "yes")
            n = int(self.headers.get("Content-Length", 0) or 0)
            raw = self.rfile.read(n)
            try:
                imported, meta, subjects_hint, skipped_blank = parse_json_to_questions(raw)
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": "解析 JSON 失败: " + str(e)})
            if not imported:
                return self._send_json(400, {"ok": False, "error": "JSON 中没有有效题目"})
            try:
                result = self._merge_imported(imported, meta, subjects_hint, update_existing)
                result["skipped_blank_rows"] = skipped_blank
                return self._send_json(200, result)
            except Exception as e:
                return self._send_json(500, {"ok": False, "error": "写入题库失败: " + str(e)})

        if p == "/api/mastery/reset":
            n = int(self.headers.get("Content-Length", 0) or 0)
            raw = self.rfile.read(n)
            try:
                payload = json.loads(raw.decode("utf-8") or "{}")
            except Exception as e:
                return self._send_json(400, {"ok": False, "error": "无效 JSON: " + str(e)})
            if payload.get("all"):
                mastery.clear(); removed = "all"
            else:
                cid = payload.get("child_id")
                if not cid: return self._send_json(400, {"ok": False, "error": "缺少 child_id 或 all=true"})
                removed = cid if cid in mastery else None
                mastery.pop(cid, None)
                stats_all = mastery.get("_stats", {})
                stats_all.pop(cid, None)
                if not stats_all:
                    mastery.pop("_stats", None)
            try:
                save_mastery()
            except Exception as e:
                return self._send_json(500, {"ok": False, "error": "写入 mastery.json 失败: " + str(e)})
            return self._send_json(200, {"ok": True, "removed": removed, "count": len([k for k in mastery if k != "_stats"])})

        if p == "/api/submit":
            n = int(self.headers.get("Content-Length", 0))
            form = {k: v[0] for k, v in parse_qs(self.rfile.read(n).decode("utf-8")).items()}
            child_id = form.get("child_id", "")
            m = mastery.setdefault(child_id, {})
            try: results = json.loads(form.get("results", "[]"))
            except Exception: results = []
            for r in results:
                k = r.get("knowledge", ""); v = m.get(k, 0.5)
                m[k] = min(1.0, v + 0.15) if r.get("correct") else max(0.0, v - 0.2)

            # 可选：今日答题统计（旧 App 不传，保持兼容）
            stats_raw = form.get("stats", "")
            if stats_raw and child_id and child_id != "_stats":
                try:
                    st = json.loads(stats_raw)
                    day = str(st.get("date") or today_str())[:10]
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
                except Exception:
                    pass
            save_mastery()
            return self._send_json(200, {"ok": True})

        return self._send_json(404, {"error": "not found"})


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8000
    print("题库：%s（%d 题，%d 学科）" % (BANK, len(QUESTIONS), len(BANK_DATA.get("subjects", []))), flush=True)
    print("掌握度：%s" % MASTERY_FILE, flush=True)
    print("openpyxl：%s" % ("已安装" if HAS_OPENPYXL else "未安装（Excel 导入导出不可用，请 pip install openpyxl）"), flush=True)
    print("答题接口：http://0.0.0.0:%d/api/next   （电视里填 http://本机IP:%d）" % (port, port), flush=True)
    print("编辑后台：http://0.0.0.0:%d/admin     （浏览器打开此地址）" % port, flush=True)
    ThreadingHTTPServer(("0.0.0.0", port), H).serve_forever()
