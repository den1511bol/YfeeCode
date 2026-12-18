#!/usr/bin/env python3
# YfeeCode PC (Windows) — developer: @yfeeeee
# Редактор кода + терминал + уроки + pygame-игры + локальные нейросети (llama.cpp Vulkan / OpenAI-endpoint).
# Только стандартная библиотека Python. Запуск: YfeeCode.bat (Python и pygame уже внутри пакета).
import json, os, re, sys, threading, time, subprocess, urllib.request, urllib.parse, urllib.error
import zipfile, io, shutil, webbrowser, ast, hashlib, mimetypes, datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(ROOT, "data"); MODELS = os.path.join(ROOT, "models")
PROJECTS = os.path.join(ROOT, "projects")
for d in (DATA, MODELS, PROJECTS): os.makedirs(d, exist_ok=True)
APP_PORT = 8770; LLAMA_PORT = 8771
WIN = os.name == "nt"
lock = threading.Lock()
state = {"llama_proc": None, "llama_model": None, "llama_log": [], "downloads": {},
         "jobs": {}, "terms": {}, "games": {}, "engine_update": {"status": "idle", "log": []}}

# ---------------- настройки / прогресс ----------------
def _load(name, default):
    try: return json.load(open(os.path.join(DATA, name), encoding="utf-8"))
    except Exception: return default
def _save(name, obj):
    json.dump(obj, open(os.path.join(DATA, name), "w", encoding="utf-8"), ensure_ascii=False, indent=1)

DEFAULT_SETTINGS = {
    "workspace": "",            # пусто = папка projects рядом с приложением
    "font_size": 14, "tab_size": 4, "autosave": True, "accent": "#e5484d",
    "ai_mode": "local",         # local | remote
    "remote_url": "http://127.0.0.1:11434/v1", "remote_key": "", "remote_model": "",
    "temperature": 0.3, "top_p": 0.9, "max_tokens": 4096, "context": 16384,
    "gpu_layers": 99, "threads": 0, "thinking": False,
    "system": "Ты сильный программист и наставник. Пиши рабочий код целиком, без сокращений и заглушек. Отвечай по-русски, коротко и по делу.",
}
def settings():
    s = dict(DEFAULT_SETTINGS); s.update(_load("settings.json", {})); return s
def workspace_root():
    w = settings().get("workspace") or PROJECTS
    os.makedirs(w, exist_ok=True); return os.path.abspath(w)
def safe_path(rel):
    """Путь внутри рабочей папки; выход наружу запрещён."""
    root = workspace_root()
    p = os.path.abspath(os.path.join(root, (rel or "").replace("\\", "/").lstrip("/")))
    if p != root and not p.startswith(root + os.sep): raise ValueError("Путь вне рабочей папки")
    return p

CATALOG = [
 # id, title, file, url, size, note, badge
 ("qwen35-9b-q4", "Qwen3.5-9B Q4_K_M", "Qwen3.5-9B-Q4_K_M.gguf",
  "https://huggingface.co/unsloth/Qwen3.5-9B-GGUF/resolve/3885219b6810b007914f3a7950a8d1b469d598a5/Qwen3.5-9B-Q4_K_M.gguf",
  5680522464, "Главная рекомендация для RTX 4060: целиком в 8 ГБ VRAM, контекст 16K. Сильная в коде и русском.", "⭐ лучшая"),
 ("qwen35-4b-q6", "Qwen3.5-4B Q6_K", "Qwen3.5-4B-Q6_K.gguf",
  "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-4B-Q6_K.gguf",
  3525956768, "Быстрая, качество почти как без сжатия. Хороша для чата и правок на лету.", "быстрая"),
 ("qwen35-4b-q4", "Qwen3.5-4B Q4_K_M", "Qwen3.5-4B-Q4_K_M.gguf",
  "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-4B-Q4_K_M.gguf",
  2740937888, "Самая лёгкая из новых Qwen3.5, очень быстрая на 4060.", ""),
 ("nanbeige43-3b-q6", "Nanbeige4.3-3B Q6_K (офиц.)", "Nanbeige4.3-3B-Q6_K.gguf",
  "https://huggingface.co/Nanbeige/Nanbeige4.3-3B-GGUF/resolve/fe50591c889c2beeb957f0bc39a9bec23783846f/Nanbeige4.3-3B-Q6_K.gguf",
  3722832480, "Официальный GGUF Nanbeige, рекомендуемый квант Q6_K, контекст до 512K (ставь разумный: 16–32K). Нужен свежий llama.cpp — кнопка обновления движка ниже.", "новая"),
 ("nanbeige43-3b-q4", "Nanbeige4.3-3B Q4_K_M (офиц.)", "Nanbeige4.3-3B-Q4_K_M.gguf",
  "https://huggingface.co/Nanbeige/Nanbeige4.3-3B-GGUF/resolve/fe50591c889c2beeb957f0bc39a9bec23783846f/Nanbeige4.3-3B-Q4_K_M.gguf",
  2793675360, "Лёгкий вариант Nanbeige4.3 для длинного контекста.", ""),
 ("qwen25coder-7b", "Qwen2.5-Coder-7B Q4_K_M", "qwen2.5-coder-7b-instruct-q4_k_m.gguf",
  "https://huggingface.co/Qwen/Qwen2.5-Coder-7B-Instruct-GGUF/resolve/13fb94bfda8c8cf22497dc57b78f391a9acb426a/qwen2.5-coder-7b-instruct-q4_k_m.gguf",
  4683073536, "Чисто кодовая модель, умеет автодополнение по середине строки (FIM). Целиком в VRAM.", "код+FIM"),
 ("qwen25coder-14b", "Qwen2.5-Coder-14B Q4_K_M", "qwen2.5-coder-14b-instruct-q4_k_m.gguf",
  "https://huggingface.co/Qwen/Qwen2.5-Coder-14B-Instruct-GGUF/resolve/d0a692ef765eefbf2fabb130b3cb2e8917e3d225/qwen2.5-coder-14b-instruct-q4_k_m.gguf",
  8988110272, "Сильнее в коде, но 9 ГБ: часть слоёв уйдёт в RAM (GPU-слоёв ~40), будет медленнее.", "частично RAM"),
 ("qwen3-4b-2507", "Qwen3-4B-Instruct-2507 Q4_K_M", "Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
  "https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF/resolve/a06e946bb6b655725eafa393f4a9745d460374c9/Qwen3-4B-Instruct-2507-Q4_K_M.gguf",
  2497281120, "Проверенная лёгкая модель из мобильного YfeeCode.", ""),
 ("qwen25coder-1_5b", "Qwen2.5-Coder-1.5B Q4_K_M", "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
  "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/f86cb2c1fa58255f8052cc32aeede1b7482d4361/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
  1117320768, "Мгновенная, для автодополнения и мелких правок.", "мгновенная"),
 ("qwen3coder-30b-a3b", "Qwen3-Coder-30B-A3B Q4_K_M (MoE)", "Qwen3-Coder-30B-A3B-Instruct-Q4_K_M.gguf",
  "https://huggingface.co/unsloth/Qwen3-Coder-30B-A3B-Instruct-GGUF/resolve/b17cb02dd882d5b6ab62fc777ad2995f19668350/Qwen3-Coder-30B-A3B-Instruct-Q4_K_M.gguf",
  18556689568, "Эксперимент: 18,5 ГБ, в 16 ГБ RAM целиком не влезет комфортно — нужен файл подкачки и терпение. Качество кода высокое.", "эксперимент"),
]

# ---------------- процессы / задания ----------------
def spawn(cmd, cwd=None, env_extra=None):
    env = dict(os.environ, PYTHONUTF8="1", PYTHONIOENCODING="utf-8")
    # движок шаблонов pygame (pgame/pgkit) доступен любому запущенному коду
    eng = os.path.join(ROOT, "templates", "engine")
    env["PYTHONPATH"] = eng + (os.pathsep + env["PYTHONPATH"] if env.get("PYTHONPATH") else "")
    if env_extra: env.update(env_extra)
    flags = subprocess.CREATE_NO_WINDOW if WIN else 0
    return subprocess.Popen(cmd, cwd=cwd or workspace_root(), env=env,
        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        text=True, encoding="utf-8", errors="replace", bufsize=1, creationflags=flags)

def new_job(cmd, cwd=None, label=""):
    jid = hashlib.md5(f"{time.time()}{cmd}".encode()).hexdigest()[:10]
    proc = spawn(cmd, cwd)
    job = {"id": jid, "label": label, "cmd": cmd if isinstance(cmd, str) else " ".join(map(str, cmd)),
           "out": "", "done": False, "code": None, "proc": proc, "started": time.time()}
    with lock: state["jobs"][jid] = job
    def reader():
        try:
            for line in proc.stdout:
                with lock: job["out"] = (job["out"] + line)[-200000:]
        except Exception: pass
        proc.wait()
        with lock: job["done"] = True; job["code"] = proc.returncode
    threading.Thread(target=reader, daemon=True).start()
    return jid

def job_view(j):
    return {"id": j["id"], "label": j["label"], "cmd": j["cmd"], "out": j["out"],
            "done": j["done"], "code": j["code"]}

def stop_proc(proc):
    if proc and proc.poll() is None:
        try:
            if WIN: subprocess.run(["taskkill", "/PID", str(proc.pid), "/T", "/F"],
                                   capture_output=True, creationflags=subprocess.CREATE_NO_WINDOW)
            else: proc.terminate()
            proc.wait(timeout=4)
        except Exception:
            try: proc.kill()
            except Exception: pass

def which(*names):
    for n in names:
        p = shutil.which(n)
        if p: return p
    return None

def run_command_for(path):
    """Команда запуска файла по расширению; (cmd, ошибка)."""
    ext = os.path.splitext(path)[1].lower(); py = sys.executable
    if ext == ".py": return [py, "-u", path], None
    if ext in (".js", ".mjs"):
        node = which("node")
        return ([node, path], None) if node else (None, "Node.js не найден в системе. Поставь Node с nodejs.org — или запускай JS через ИИ/браузер (HTML).")
    if ext in (".html", ".htm"): return ("__preview__", None)
    if ext in (".cpp", ".cc", ".c"):
        g = which("g++", "clang++")
        if not g: return None, "Компилятор C++ не найден (g++/clang++). Поставь MSYS2 или Visual Studio Build Tools, либо компилируй в терминале."
        exe = os.path.splitext(path)[0] + (".exe" if WIN else "")
        return ("__compile_run__", [g, "-std=c++17", "-O2", path, "-o", exe], exe), None
    if ext == ".cs":
        d = which("dotnet")
        return ([d, "run", "--project", os.path.dirname(path)], None) if d else (None, ".NET SDK не найден. Поставь с dotnet.microsoft.com.")
    if ext in (".bat", ".cmd") and WIN: return ["cmd", "/c", path], None
    if ext == ".ps1" and WIN: return ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", path], None
    if ext == ".sh": return ["bash", path], None
    return None, f"Не знаю, как запускать {ext or 'файл без расширения'}"

# ---------------- форматирование и автоисправление ----------------
def autofix_python(code):
    fixes = []
    orig = code
    code = code.replace("\u201c", '"').replace("\u201d", '"').replace("\u2018", "'").replace("\u2019", "'")
    if code != orig: fixes.append("умные кавычки → обычные")
    lines = code.split("\n"); out = []
    for ln in lines:
        s = ln.rstrip()
        if "\t" in s[:len(s) - len(s.lstrip())]:
            s = s.expandtabs(4); fixes.append("табы в отступах → 4 пробела")
        m = re.match(r"^(\s*)(Print|PRINT|Input|INPUT|Len|Range|Str|Int|Float|List|Dict|Set|True|TRUE|False|FALSE|None|NONE)\s*\(", s)
        if m and m.group(2) not in ("True", "False", "None"):
            s = m.group(1) + m.group(2).lower() + s[m.end(2):]; fixes.append(f"{m.group(2)} → {m.group(2).lower()}")
        s2 = re.sub(r"\btrue\b", "True", re.sub(r"\bfalse\b", "False", re.sub(r"\bnull\b", "None", s)))
        if s2 != s and not re.search(r"['\"]", s): s = s2; fixes.append("true/false/null → True/False/None")
        # if x = 5:  ->  if x == 5:
        m = re.match(r"^(\s*(?:if|elif|while)\s+.+?)(?<![=!<>+\-*/%])=(?!=)(.+)$", s)
        if m and "==" not in s:
            s = m.group(1) + "==" + m.group(2); fixes.append("= в условии → ==")
        # пропущенное двоеточие
        if re.match(r"^\s*(if|elif|else|for|while|def|class|try|except|finally|with)\b[^#]*$", s) \
           and not s.rstrip().endswith(":") and s.count("(") == s.count(")"):
            s = s.rstrip() + ":"; fixes.append("добавлено двоеточие в конце блока")
        out.append(s)
    code = "\n".join(out)
    # незакрытые скобки в конце файла
    try: ast.parse(code)
    except SyntaxError:
        bal = {c: code.count(c) for c in "()[]{}"}
        add = ")" * max(0, bal["("] - bal[")"]) + "]" * max(0, bal["["] - bal["]"]) + "}" * max(0, bal["{"] - bal["}"])
        if add and code.rstrip() and not code.rstrip().endswith((",", "\\")):
            cand = code.rstrip() + add + "\n"
            try: ast.parse(cand); code = cand; fixes.append(f"закрыты скобки: {add}")
            except SyntaxError: pass
    return code, sorted(set(fixes))

def format_python(code):
    code, fixes = autofix_python(code)
    lines = [ln.rstrip() for ln in code.split("\n")]
    out = []
    for i, ln in enumerate(lines):
        stripped = ln.strip()
        if re.match(r"^(def|class)\s", stripped) and out and out[-1].strip() and not out[-1].lstrip().startswith("@"):
            out.append("")
        if stripped == "" and out and out[-1] == "": continue
        # пробелы вокруг операторов вне строк — осторожно, только простые случаи
        if stripped and not stripped.startswith("#") and "'" not in ln and '"' not in ln:
            ln = re.sub(r"\s*([+\-*/%]=|==|!=|>=|<=)\s*", r" \1 ", ln)
            ln = re.sub(r"(?<![=!<>+\-*/%])=(?!=)", " = ", ln)
            ln = re.sub(r",(?=\S)", ", ", ln)
            ln = re.sub(r" {2,}", " ", ln) if not ln.startswith(" ") else \
                 ln[:len(ln) - len(ln.lstrip())] + re.sub(r" {2,}", " ", ln.lstrip())
        out.append(ln)
    while out and out[-1] == "": out.pop()
    return "\n".join(out) + "\n", fixes

def format_brace(code, tab=4):
    """JS/C++/C#/CSS: отступы по фигурным скобкам."""
    out, depth = [], 0
    for raw in code.split("\n"):
        s = raw.strip()
        if not s:
            if out and out[-1] != "": out.append("")
            continue
        if s.startswith("}"): depth = max(0, depth - 1)
        out.append(" " * tab * depth + s)
        depth += s.count("{") - s.count("}")
        if s.startswith("}"): depth = max(0, depth)
        depth = max(0, depth)
    return "\n".join(out).strip() + "\n"

def format_html(code, tab=2):
    out, depth = [], 0
    void = {"br", "img", "input", "hr", "meta", "link", "source"}
    for raw in re.split(r"\n", code):
        s = raw.strip()
        if not s: continue
        if s.startswith("</"): depth = max(0, depth - 1)
        out.append(" " * tab * depth + s)
        m = re.match(r"<([a-zA-Z0-9]+)(\s|>)", s)
        if m and m.group(1).lower() not in void and not s.endswith("/>") and f"</{m.group(1)}>" not in s:
            depth += 1
    return "\n".join(out) + "\n"

def do_format(lang, code):
    lang = (lang or "").lower()
    if lang in ("py", "python"): c, f = format_python(code); return c, f
    if lang == "json":
        try: return json.dumps(json.loads(code), ensure_ascii=False, indent=2) + "\n", []
        except Exception as e: raise ValueError("JSON не разбирается: " + str(e))
    if lang in ("html", "htm"): return format_html(code), []
    if lang in ("js", "css", "cpp", "c", "cs", "java", "kt"): return format_brace(code), []
    return code.rstrip() + "\n", []

def check_syntax(lang, code):
    lang = (lang or "").lower()
    if lang in ("py", "python"):
        try: ast.parse(code); return {"ok": True, "msg": "Синтаксис Python в порядке ✓"}
        except SyntaxError as e:
            return {"ok": False, "line": e.lineno, "msg": f"Строка {e.lineno}: {e.msg}"}
    if lang == "json":
        try: json.loads(code); return {"ok": True, "msg": "JSON в порядке ✓"}
        except Exception as e: return {"ok": False, "msg": str(e)}
    if lang in ("js", "mjs"):
        node = which("node")
        if not node: return {"ok": None, "msg": "Node.js не найден — проверить JS нечем"}
        tmp = os.path.join(DATA, "_check.js"); open(tmp, "w", encoding="utf-8").write(code)
        r = subprocess.run([node, "--check", tmp], capture_output=True, text=True, timeout=15)
        return {"ok": r.returncode == 0, "msg": (r.stderr or "Синтаксис JS в порядке ✓").strip()[-500:]}
    return {"ok": None, "msg": "Для этого языка встроенной проверки нет"}

# ---------------- ИИ: локальная модель (llama.cpp) ----------------
def engine_exe():
    for name in ("llama-server.exe", "llama-server"):
        p = os.path.join(ROOT, "engine", name)
        if os.path.exists(p): return p
    return which("llama-server")

def start_model(name):
    stop_model()
    s = settings(); exe = engine_exe()
    if not exe: return {"error": "Движок llama-server не найден в папке engine"}
    path = os.path.join(MODELS, os.path.basename(name))
    if not os.path.exists(path): return {"error": "Файл модели не найден: " + name}
    cmd = [exe, "-m", path, "-c", str(int(s["context"])), "-ngl", str(int(s["gpu_layers"])),
           "--host", "127.0.0.1", "--port", str(LLAMA_PORT), "--jinja"]
    if int(s.get("threads") or 0): cmd += ["-t", str(int(s["threads"]))]
    if not s.get("thinking"): cmd += ["--reasoning-format", "none"]
    proc = spawn(cmd, cwd=os.path.dirname(exe))
    with lock: state["llama_proc"] = proc; state["llama_model"] = os.path.basename(name); state["llama_log"] = []
    def reader():
        for line in proc.stdout:
            with lock:
                state["llama_log"].append(line.rstrip()); state["llama_log"] = state["llama_log"][-200:]
    threading.Thread(target=reader, daemon=True).start()
    for _ in range(360):
        if proc.poll() is not None:
            return {"error": "Модель не запустилась. Последние строки движка:\n" + "\n".join(state["llama_log"][-15:]) +
                    "\n\nЕсли модель новая (Qwen3.5/Nanbeige) — нажми «Обновить движок llama.cpp» в разделе ИИ."}
        try:
            urllib.request.urlopen(f"http://127.0.0.1:{LLAMA_PORT}/health", timeout=2)
            return {"ok": True, "model": os.path.basename(name)}
        except Exception: time.sleep(0.5)
    return {"error": "Таймаут запуска модели (180 сек). Смотри лог движка в разделе ИИ."}

def stop_model():
    with lock: proc = state["llama_proc"]; state["llama_proc"] = None; state["llama_model"] = None
    stop_proc(proc)

def ai_base():
    """(base_url, api_key, model_name) активного ИИ."""
    s = settings()
    if s.get("ai_mode") == "remote":
        return (s["remote_url"].rstrip("/"), s.get("remote_key", ""), s.get("remote_model", ""))
    return (f"http://127.0.0.1:{LLAMA_PORT}/v1", "", state["llama_model"] or "local")

def download(url, dest, key):
    part = dest + ".part"
    done = os.path.getsize(part) if os.path.exists(part) else 0
    req = urllib.request.Request(url, headers={"User-Agent": "YfeeCode-PC"})
    if done: req.add_header("Range", f"bytes={done}-")
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            if done and r.status != 206: done = 0
            total = done + int(r.headers.get("Content-Length") or 0)
            with open(part, "ab" if done else "wb") as f:
                while True:
                    if state["downloads"].get(key, {}).get("cancel"): raise IOError("Отменено")
                    chunk = r.read(1 << 20)
                    if not chunk: break
                    f.write(chunk); done += len(chunk)
                    state["downloads"][key] = {"done": done, "total": total, "name": os.path.basename(dest)}
        os.replace(part, dest)
        state["downloads"][key] = {"done": done, "total": total, "name": os.path.basename(dest), "finished": True}
    except Exception as e:
        state["downloads"][key] = {"done": done, "total": 0, "name": os.path.basename(dest), "error": str(e)}

def update_engine():
    """Скачать свежий llama.cpp Vulkan (win) с GitHub releases и заменить папку engine."""
    eu = state["engine_update"]; eu.update(status="working", log=[])
    def log(m): eu["log"].append(m)
    try:
        stop_model()
        req = urllib.request.Request("https://api.github.com/repos/ggml-org/llama.cpp/releases/latest",
                                     headers={"User-Agent": "YfeeCode-PC", "Accept": "application/vnd.github+json"})
        rel = json.load(urllib.request.urlopen(req, timeout=30))
        asset = None
        for a in rel.get("assets", []):
            n = a["name"].lower()
            if "win" in n and "vulkan" in n and n.endswith(".zip") and "x64" in n: asset = a; break
        if not asset: raise IOError("В последнем релизе llama.cpp не нашёл win-vulkan-x64 zip")
        log(f"Релиз {rel.get('tag_name')}: {asset['name']} ({asset['size']//1048576} МБ)")
        zp = os.path.join(DATA, "engine.zip")
        download(asset["browser_download_url"], zp, "engine")
        if state["downloads"].get("engine", {}).get("error"):
            raise IOError(state["downloads"]["engine"]["error"])
        newdir = os.path.join(ROOT, "engine-new")
        if os.path.isdir(newdir): shutil.rmtree(newdir)
        os.makedirs(newdir)
        with zipfile.ZipFile(zp) as z: z.extractall(newdir)
        # zip может содержать вложенную папку
        exe = None
        for base, _, files in os.walk(newdir):
            if "llama-server.exe" in files: exe = base; break
        if not exe: raise IOError("В архиве нет llama-server.exe")
        old = os.path.join(ROOT, "engine-old")
        if os.path.isdir(old): shutil.rmtree(old, ignore_errors=True)
        if os.path.isdir(os.path.join(ROOT, "engine")): os.rename(os.path.join(ROOT, "engine"), old)
        os.rename(exe, os.path.join(ROOT, "engine"))
        shutil.rmtree(newdir, ignore_errors=True); shutil.rmtree(old, ignore_errors=True)
        os.remove(zp)
        eu["status"] = "idle"; log(f"Движок обновлён до {rel.get('tag_name')} ✓ Запусти модель снова.")
    except Exception as e:
        eu["status"] = "error"; log("Ошибка: " + str(e))

def hf_get(path):
    req = urllib.request.Request("https://huggingface.co" + path, headers={"User-Agent": "YfeeCode-PC"})
    with urllib.request.urlopen(req, timeout=30) as r: return json.load(r)

# ---------------- уроки / практика / прогресс ----------------
_lessons = None; _practices = None
def lessons_data():
    global _lessons
    if _lessons is None: _lessons = _load("lessons.json", [])
    return _lessons
def practices_data():
    global _practices
    if _practices is None: _practices = _load("practices.json", [])
    return _practices

def progress():
    return _load("progress.json", {"xp": 0, "done": {}, "practice": {}, "streak": 0, "last": ""})
def touch_progress(p, gained, key=None, store="done"):
    today = datetime.date.today().isoformat()
    if p.get("last") != today:
        y = (datetime.date.today() - datetime.timedelta(days=1)).isoformat()
        p["streak"] = p.get("streak", 0) + 1 if p.get("last") == y else 1
        p["last"] = today
    first = True
    if key:
        first = not p[store].get(key); p[store][key] = True
    p["xp"] = p.get("xp", 0) + (gained if first else max(1, gained // 3))
    _save("progress.json", p); return p

def check_practice(pr, code):
    for c in pr.get("checks", []):
        try:
            if not re.search(c["regex"], code): return {"ok": False, "msg": c["message"]}
        except re.error: pass
    if pr.get("expectOut") is not None and pr.get("lang") == "PYTHON":
        tmp = os.path.join(DATA, "_practice.py"); open(tmp, "w", encoding="utf-8").write(code)
        try:
            r = subprocess.run([sys.executable, "-u", tmp], capture_output=True, text=True,
                               encoding="utf-8", errors="replace", timeout=8, cwd=DATA)
        except subprocess.TimeoutExpired:
            return {"ok": False, "msg": "Код работает дольше 8 секунд — похоже на бесконечный цикл."}
        out = (r.stdout or "").replace("\r\n", "\n").strip()
        if r.returncode != 0:
            return {"ok": False, "msg": "Ошибка при запуске:\n" + (r.stderr or "")[-600:]}
        if out != pr["expectOut"].strip():
            return {"ok": False, "msg": f"Вывод не совпал.\nОжидалось:\n{pr['expectOut'].strip()}\nПолучено:\n{out or '(пусто)'}"}
        return {"ok": True, "msg": "Код запущен, вывод верный ✓"}
    return {"ok": True, "msg": "Структура решения верная ✓"}

# ---------------- шаблоны кода и игр ----------------
CODE_TEMPLATES = [
 ("Python: пустой скрипт", "main.py", "# YfeeCode\n\ndef main():\n    print(\"Привет!\")\n\n\nif __name__ == \"__main__\":\n    main()\n"),
 ("Python: Telegram-бот (telebot)", "bot.py", "import telebot\n\nTOKEN = open(\"token.txt\").read().strip()  # токен от @BotFather в файл token.txt рядом\nbot = telebot.TeleBot(TOKEN)\n\n\n@bot.message_handler(commands=[\"start\"])\ndef start(message):\n    bot.reply_to(message, \"Привет! Бот работает\")\n\n\n@bot.message_handler(func=lambda m: True)\ndef echo(message):\n    bot.reply_to(message, message.text)\n\n\nprint(\"Бот запущен\")\nbot.infinity_polling()\n"),
 ("Python: pygame окно", "game.py", "import pygame\n\npygame.init()\nscreen = pygame.display.set_mode((800, 600))\npygame.display.set_caption(\"Моя игра\")\nclock = pygame.time.Clock()\nx, y = 400, 300\nrunning = True\nwhile running:\n    for event in pygame.event.get():\n        if event.type == pygame.QUIT:\n            running = False\n    keys = pygame.key.get_pressed()\n    if keys[pygame.K_LEFT]: x -= 5\n    if keys[pygame.K_RIGHT]: x += 5\n    if keys[pygame.K_UP]: y -= 5\n    if keys[pygame.K_DOWN]: y += 5\n    screen.fill((20, 22, 34))\n    pygame.draw.circle(screen, (229, 72, 77), (x, y), 30)\n    pygame.display.flip()\n    clock.tick(60)\npygame.quit()\n"),
 ("HTML: страница", "index.html", "<!DOCTYPE html>\n<html lang=\"ru\">\n<head>\n<meta charset=\"utf-8\">\n<title>Моя страница</title>\n<style>\n  body { background: #14161f; color: #eee; font-family: sans-serif; text-align: center; }\n  button { background: #e5484d; color: white; border: 0; padding: 10px 22px; border-radius: 10px; cursor: pointer; }\n</style>\n</head>\n<body>\n<h1>Привет!</h1>\n<p>Счёт: <b id=\"n\">0</b></p>\n<button onclick=\"n.textContent = +n.textContent + 1\">+1</button>\n</body>\n</html>\n"),
 ("JavaScript: скрипт (Node)", "main.js", "console.log(\"Привет из Node!\");\n\nfor (let i = 1; i <= 5; i++) {\n  console.log(i, i * i);\n}\n"),
 ("C++: программа", "main.cpp", "#include <iostream>\nusing namespace std;\n\nint main() {\n    cout << \"Привет!\" << endl;\n    return 0;\n}\n"),
 ("C#: программа", "Program.cs", "using System;\n\nclass Program {\n    static void Main() {\n        Console.WriteLine(\"Привет!\");\n    }\n}\n"),
]

GAME_TITLES = {"snake": "🐍 Змейка", "flappy": "🐤 Flappy", "breakout": "🧱 Breakout",
               "shooter": "🚀 Шутер", "platformer": "🏃 Платформер"}
def game_templates():
    out = []
    for kind in ("games", "demos"):
        d = os.path.join(ROOT, "templates", kind)
        if os.path.isdir(d):
            for f in sorted(os.listdir(d)):
                if f.endswith(".py"):
                    name = f[:-3]
                    out.append({"kind": kind, "file": f, "name": name,
                                "title": GAME_TITLES.get(name, name.replace("_", " "))})
    return out

def create_game(kind, file, proj_name):
    src = os.path.join(ROOT, "templates", kind, os.path.basename(file))
    if not os.path.exists(src): raise ValueError("Шаблон не найден")
    safe = re.sub(r"[^\w\- ]+", "", proj_name, flags=re.U).strip() or "Игра"
    dest = os.path.join(workspace_root(), safe)
    n = 2
    while os.path.exists(dest): dest = os.path.join(workspace_root(), f"{safe} {n}"); n += 1
    os.makedirs(dest)
    shutil.copy(src, os.path.join(dest, "main.py"))
    for f in ("pgame.py", "pgkit.py"):
        p = os.path.join(ROOT, "templates", "engine", f)
        if os.path.exists(p): shutil.copy(p, os.path.join(dest, f))
    media = os.path.join(ROOT, "templates", "media")
    if os.path.isdir(media):
        for f in os.listdir(media): shutil.copy(os.path.join(media, f), os.path.join(dest, f))
    rel = os.path.relpath(os.path.join(dest, "main.py"), workspace_root()).replace(os.sep, "/")
    return {"path": rel, "dir": os.path.relpath(dest, workspace_root()).replace(os.sep, "/")}

def ensure_starter():
    """Первый запуск: приветственный проект, чтобы редактор не был пуст."""
    root = workspace_root()
    if [x for x in os.listdir(root) if not x.startswith(".")]: return
    d = os.path.join(root, "Привет"); os.makedirs(d, exist_ok=True)
    open(os.path.join(d, "main.py"), "w", encoding="utf-8").write(
        "# Привет! Это твой первый проект в YfeeCode PC.\n"
        "# Нажми ▶ Запуск (Ctrl+Enter). Уроки — в разделе слева, игры — в «Игры», ИИ — в «ИИ».\n\n"
        "name = input(\"Как тебя зовут? \")\n"
        "print(f\"Привет, {name}! Python работает.\")\n\n"
        "for i in range(1, 6):\n    print(i, \"*\", i, \"=\", i * i)\n")
    open(os.path.join(d, "index.html"), "w", encoding="utf-8").write(CODE_TEMPLATES[3][2])

# ---------------- HTTP ----------------
def tree(rel="", depth=0):
    p = safe_path(rel); out = []
    try: names = sorted(os.listdir(p), key=lambda x: (not os.path.isdir(os.path.join(p, x)), x.lower()))
    except Exception: return out
    for name in names:
        if name in (".git", "__pycache__", "node_modules", ".save.json"): continue
        full = os.path.join(p, name); r = (rel + "/" + name).strip("/")
        if os.path.isdir(full):
            out.append({"name": name, "path": r, "dir": True,
                        "children": tree(r, depth + 1) if depth < 6 else []})
        else:
            out.append({"name": name, "path": r, "dir": False, "size": os.path.getsize(full)})
    return out

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def send_json(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body))); self.end_headers()
        self.wfile.write(body)
    def body_json(self):
        n = int(self.headers.get("Content-Length") or 0)
        return json.loads(self.rfile.read(n).decode("utf-8")) if n else {}

    def do_GET(self):
        u = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(u.query)
        try:
            if u.path in ("/", "/index.html"):
                body = open(os.path.join(ROOT, "page.html"), encoding="utf-8").read().encode()
                self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
            elif u.path in ("/icon.png", "/favicon.ico"):
                fn = "icon.png" if u.path.endswith("png") else "icon.ico"
                body = open(os.path.join(ROOT, fn), "rb").read()
                self.send_response(200)
                self.send_header("Content-Type", "image/png" if fn.endswith("png") else "image/x-icon")
                self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
            elif u.path.startswith("/preview/"):
                rel = urllib.parse.unquote(u.path[len("/preview/"):])
                p = safe_path(rel)
                body = open(p, "rb").read()
                self.send_response(200)
                self.send_header("Content-Type", mimetypes.guess_type(p)[0] or "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
            elif u.path == "/api/state":
                s = settings()
                try:
                    import pygame; pg = pygame.version.ver
                except Exception: pg = None
                self.send_json({"settings": s, "workspace": workspace_root(), "progress": progress(),
                    "python": sys.version.split()[0], "pygame": pg, "win": WIN,
                    "engine": bool(engine_exe()), "llama_model": state["llama_model"],
                    "node": bool(which("node")), "gpp": bool(which("g++", "clang++")),
                    "dotnet": bool(which("dotnet")),
                    "templates": [{"title": t, "file": f, "body": b} for t, f, b in CODE_TEMPLATES],
                    "games": game_templates()})
            elif u.path == "/api/files": self.send_json({"tree": tree(), "root": workspace_root()})
            elif u.path == "/api/lessons": self.send_json({"courses": lessons_data()})
            elif u.path == "/api/practices": self.send_json({"practices": practices_data()})
            elif u.path == "/api/job":
                j = state["jobs"].get(q.get("id", [""])[0])
                self.send_json(job_view(j) if j else {"error": "задание не найдено"})
            elif u.path == "/api/term/out":
                t = state["terms"].get(q.get("id", [""])[0])
                if not t: self.send_json({"error": "терминал не найден"})
                else:
                    with lock: out, t["buf"] = t["buf"], ""
                    self.send_json({"out": out, "done": t["proc"].poll() is not None})
            elif u.path == "/api/ai/models":
                local = []
                for f in sorted(os.listdir(MODELS)):
                    if f.lower().endswith(".gguf"):
                        local.append({"name": f, "size": os.path.getsize(os.path.join(MODELS, f))})
                self.send_json({"catalog": [dict(zip(("id", "title", "file", "url", "size", "note", "badge"), c)) for c in CATALOG],
                    "local": local, "running": state["llama_model"], "log": state["llama_log"][-40:],
                    "downloads": state["downloads"], "engine_update": state["engine_update"]})
            elif u.path == "/api/ai/hf/search":
                query = urllib.parse.quote(q.get("q", [""])[0])
                data = hf_get(f"/api/models?search={query}&filter=gguf&sort=downloads&direction=-1&limit=25")
                self.send_json({"results": [{"id": m["id"], "downloads": m.get("downloads", 0),
                                             "likes": m.get("likes", 0)} for m in data]})
            elif u.path == "/api/ai/hf/files":
                repo = q.get("repo", [""])[0]
                data = hf_get(f"/api/models/{repo}?blobs=true")
                files = [{"name": s["rfilename"], "size": s.get("size", 0),
                          "url": f"https://huggingface.co/{repo}/resolve/main/{urllib.parse.quote(s['rfilename'])}"}
                         for s in data.get("siblings", []) if s["rfilename"].lower().endswith(".gguf")]
                self.send_json({"files": files})
            elif u.path == "/api/ai/remote/models":
                base = q.get("url", [""])[0].rstrip("/")
                req = urllib.request.Request(base + "/models", headers={"User-Agent": "YfeeCode-PC"})
                key = q.get("key", [""])[0]
                if key: req.add_header("Authorization", "Bearer " + key)
                with urllib.request.urlopen(req, timeout=10) as r: data = json.load(r)
                self.send_json({"models": [m.get("id") for m in data.get("data", [])]})
            else: self.send_json({"error": "not found"}, 404)
        except Exception as e:
            self.send_json({"error": str(e)}, 500)

    def do_POST(self):
        u = urllib.parse.urlparse(self.path)
        try:
            if u.path == "/api/ai/import":  # сырой файл GGUF в теле, имя в заголовке
                name = os.path.basename(urllib.parse.unquote(self.headers.get("X-Filename", "model.gguf")))
                if not name.lower().endswith(".gguf"): return self.send_json({"error": "Нужен файл .gguf"})
                n = int(self.headers.get("Content-Length") or 0); done = 0
                dest = os.path.join(MODELS, name)
                with open(dest + ".part", "wb") as f:
                    while done < n:
                        chunk = self.rfile.read(min(1 << 20, n - done))
                        if not chunk: break
                        f.write(chunk); done += len(chunk)
                os.replace(dest + ".part", dest)
                return self.send_json({"ok": True, "name": name, "size": done})
            b = self.body_json()
            p = u.path
            if p == "/api/settings":
                s = settings(); s.update({k: v for k, v in b.items() if k in DEFAULT_SETTINGS})
                _save("settings.json", s); ensure_starter(); self.send_json({"ok": True, "settings": s, "workspace": workspace_root()})
            elif p == "/api/file/read":
                fp = safe_path(b["path"])
                self.send_json({"path": b["path"], "text": open(fp, encoding="utf-8", errors="replace").read()})
            elif p == "/api/file/write":
                fp = safe_path(b["path"]); os.makedirs(os.path.dirname(fp), exist_ok=True)
                open(fp, "w", encoding="utf-8").write(b.get("text", "")); self.send_json({"ok": True})
            elif p == "/api/file/create":
                fp = safe_path(b["path"])
                if os.path.exists(fp): return self.send_json({"error": "Уже существует"})
                if b.get("dir"): os.makedirs(fp)
                else:
                    os.makedirs(os.path.dirname(fp), exist_ok=True)
                    open(fp, "w", encoding="utf-8").write(b.get("text", ""))
                self.send_json({"ok": True})
            elif p == "/api/file/rename":
                os.rename(safe_path(b["path"]), safe_path(b["new"])); self.send_json({"ok": True})
            elif p == "/api/file/delete":
                fp = safe_path(b["path"])
                if os.path.isdir(fp): shutil.rmtree(fp)
                else: os.remove(fp)
                self.send_json({"ok": True})
            elif p == "/api/run":
                fp = safe_path(b["path"])
                if b.get("text") is not None: open(fp, "w", encoding="utf-8").write(b["text"])
                cmd, err = run_command_for(fp)
                if err: return self.send_json({"error": err})
                if cmd == "__preview__":
                    return self.send_json({"preview": "/preview/" + urllib.parse.quote(b["path"])})
                if isinstance(cmd, tuple) and cmd[0] == "__compile_run__":
                    _, compile_cmd, exe = cmd
                    r = subprocess.run(compile_cmd, capture_output=True, text=True, timeout=120)
                    if r.returncode != 0:
                        return self.send_json({"error": "Ошибка компиляции:\n" + (r.stderr or r.stdout)[-1500:]})
                    cmd = [exe]
                jid = new_job(cmd, cwd=os.path.dirname(fp), label=os.path.basename(fp))
                self.send_json({"job": jid})
            elif p == "/api/job/input":
                j = state["jobs"].get(b["id"])
                if j and j["proc"].poll() is None:
                    j["proc"].stdin.write(b.get("text", "") + "\n"); j["proc"].stdin.flush()
                    with lock: j["out"] += b.get("text", "") + "\n"
                self.send_json({"ok": True})
            elif p == "/api/job/stop":
                j = state["jobs"].get(b["id"])
                if j: stop_proc(j["proc"])
                self.send_json({"ok": True})
            elif p == "/api/term/start":
                shell = b.get("shell", "powershell" if WIN else "bash")
                if shell == "powershell": cmd = ["powershell", "-NoLogo", "-NoProfile", "-NoExit", "-Command",
                       "[Console]::OutputEncoding=[Text.Encoding]::UTF8; $OutputEncoding=[Text.Encoding]::UTF8"]
                elif shell == "cmd": cmd = ["cmd", "/K", "chcp 65001 >nul"]
                elif shell == "python": cmd = [sys.executable, "-u", "-i"]
                else: cmd = ["bash"]
                proc = spawn(cmd)
                tid = hashlib.md5(str(time.time()).encode()).hexdigest()[:10]
                t = {"proc": proc, "buf": ""}
                with lock: state["terms"][tid] = t
                def reader():
                    try:
                        for line in proc.stdout:
                            with lock: t["buf"] = (t["buf"] + line)[-100000:]
                    except Exception: pass
                threading.Thread(target=reader, daemon=True).start()
                self.send_json({"id": tid, "shell": shell})
            elif p == "/api/term/input":
                t = state["terms"].get(b["id"])
                if t and t["proc"].poll() is None:
                    t["proc"].stdin.write(b.get("text", "") + "\n"); t["proc"].stdin.flush()
                self.send_json({"ok": True})
            elif p == "/api/term/stop":
                t = state["terms"].pop(b["id"], None)
                if t: stop_proc(t["proc"])
                self.send_json({"ok": True})
            elif p == "/api/format":
                code, fixes = do_format(b.get("lang", ""), b.get("code", ""))
                self.send_json({"code": code, "fixes": fixes})
            elif p == "/api/check":
                self.send_json(check_syntax(b.get("lang", ""), b.get("code", "")))
            elif p == "/api/progress":
                pr = progress()
                if b.get("lesson"): pr = touch_progress(pr, int(b.get("xp", 30)), b["lesson"], "done")
                elif b.get("practice"): pr = touch_progress(pr, int(b.get("xp", 20)), b["practice"], "practice")
                self.send_json({"progress": pr})
            elif p == "/api/practice/check":
                pr = next((x for x in practices_data() if x["id"] == b["id"]), None)
                if not pr: return self.send_json({"error": "задание не найдено"})
                self.send_json(check_practice(pr, b.get("code", "")))
            elif p == "/api/games/create":
                self.send_json(create_game(b["kind"], b["file"], b.get("name", "Игра")))
            elif p == "/api/games/run":
                fp = safe_path(b["path"])
                jid = new_job([sys.executable, "-u", fp], cwd=os.path.dirname(fp), label="🎮 " + os.path.basename(fp))
                self.send_json({"job": jid})
            elif p == "/api/pip":
                pkg = b.get("package", "").strip()
                if not re.match(r"^[A-Za-z0-9_.\-\[\],=<>!~ ]+$", pkg) or ";" in pkg or "&" in pkg:
                    return self.send_json({"error": "Странное имя пакета"})
                boot = os.path.join(DATA, "pip_bootstrap.py")
                script = ("import subprocess,sys,urllib.request,os\n"
                          "try:\n import pip\n"
                          "except ImportError:\n"
                          " urllib.request.urlretrieve('https://bootstrap.pypa.io/get-pip.py','get-pip.py')\n"
                          " subprocess.run([sys.executable,'get-pip.py','--no-warn-script-location'],check=True)\n"
                          f"subprocess.run([sys.executable,'-m','pip','install','--no-warn-script-location']+{pkg.split()!r},check=True)\n"
                          "print('Готово ✓')\n")
                open(boot, "w", encoding="utf-8").write(script)
                jid = new_job([sys.executable, "-u", boot], cwd=DATA, label="pip install " + pkg)
                self.send_json({"job": jid})
            elif p == "/api/open":
                target = workspace_root() if b.get("what") == "workspace" else ROOT
                if WIN: os.startfile(target)
                elif sys.platform == "darwin": subprocess.Popen(["open", target])
                else: subprocess.Popen(["xdg-open", target])
                self.send_json({"ok": True})
            elif p == "/api/ai/download":
                url, name = b["url"], os.path.basename(b["name"])
                key = name
                state["downloads"][key] = {"done": 0, "total": 0, "name": name}
                threading.Thread(target=download, args=(url, os.path.join(MODELS, name), key), daemon=True).start()
                self.send_json({"ok": True, "key": key})
            elif p == "/api/ai/download/cancel":
                d = state["downloads"].get(b["key"])
                if d: d["cancel"] = True
                self.send_json({"ok": True})
            elif p == "/api/ai/start": self.send_json(start_model(b["name"]))
            elif p == "/api/ai/stop": stop_model(); self.send_json({"ok": True})
            elif p == "/api/ai/delete":
                if state["llama_model"] == os.path.basename(b["name"]): stop_model()
                os.remove(os.path.join(MODELS, os.path.basename(b["name"]))); self.send_json({"ok": True})
            elif p == "/api/ai/import_path":
                src = b["path"].strip().strip('"')
                if not os.path.isfile(src) or not src.lower().endswith(".gguf"):
                    return self.send_json({"error": "Файл .gguf по этому пути не найден"})
                dest = os.path.join(MODELS, os.path.basename(src))
                if os.path.abspath(src) != os.path.abspath(dest): shutil.copy(src, dest)
                self.send_json({"ok": True, "name": os.path.basename(dest)})
            elif p == "/api/ai/engine/update":
                threading.Thread(target=update_engine, daemon=True).start(); self.send_json({"ok": True})
            elif p == "/api/ai/chat":
                self.ai_chat(b)
            else: self.send_json({"error": "not found"}, 404)
        except Exception as e:
            try: self.send_json({"error": str(e)}, 500)
            except Exception: pass

    def ai_chat(self, b):
        """Стриминг чата: проксируем SSE от llama-server / Ollama / LM Studio / телефона."""
        s = settings(); base, key, model = ai_base()
        if s.get("ai_mode") == "local" and not state["llama_model"]:
            return self.send_json({"error": "Локальная модель не запущена. Скачай и запусти её в разделе ИИ — или переключись на внешний endpoint (Ollama/LM Studio/телефон)."})
        if s.get("ai_mode") == "remote" and not model:
            return self.send_json({"error": "Не выбрана модель внешнего endpoint. В разделе ИИ нажми «Проверить» и выбери модель."})
        payload = {"model": model, "messages": b["messages"], "stream": True,
                   "temperature": float(b.get("temperature", s["temperature"])),
                   "top_p": float(s["top_p"]), "max_tokens": int(b.get("max_tokens", s["max_tokens"]))}
        req = urllib.request.Request(base + "/chat/completions",
            data=json.dumps(payload).encode(), headers={"Content-Type": "application/json"})
        if key: req.add_header("Authorization", "Bearer " + key)
        try:
            resp = urllib.request.urlopen(req, timeout=30)
        except urllib.error.HTTPError as e:
            return self.send_json({"error": f"Endpoint ответил {e.code}: " + e.read().decode('utf-8', 'replace')[-400:]})
        except Exception as e:
            return self.send_json({"error": f"Не достучался до ИИ ({base}): {e}"})
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache"); self.end_headers()
        try:
            for line in resp:
                self.wfile.write(line); self.wfile.flush()
        except Exception: pass

def main():
    ensure_starter()
    srv = ThreadingHTTPServer(("127.0.0.1", APP_PORT), Handler)
    url = f"http://127.0.0.1:{APP_PORT}"
    print(f"YfeeCode PC: {url}  (рабочая папка: {workspace_root()})")
    if "--no-browser" not in sys.argv:
        threading.Timer(0.6, lambda: webbrowser.open(url)).start()
    try: srv.serve_forever()
    except KeyboardInterrupt: pass
    finally: stop_model()

if __name__ == "__main__":
    main()
