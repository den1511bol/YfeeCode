#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Automatic checks of the model answers (no external dependencies). Developer: @yfeeeee

Usage: score.py tasks.json answers.jsonl [--model NAME] [--out result.json] [--ids a,b] [--cats web,python]

Answer line (from llm_eval): {"id", "rep", "ok", "error", "text", "ms", "tokens", "tok_s", "hit_limit"}.
Per answer every check is worth one point; task score = passed/total, task "pass" = all checks passed.
The parsing of fenced code mirrors AiLogic.parse / extractEdit / cleanFim in the app.
"""
import ast
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from html.parser import HTMLParser

FIM_STOPS = ["<|endoftext|>", "<|fim_pad|>", "<|file_sep|>", "<|im_end|>"]
CODE_ONLY_PROSE_MAX = 80    # chars of prose outside the block allowed for "only code" answers
FIX_PROSE_MAX = 400         # "fix" answers may have a short "Причины: ..." line
FIM_MAX_CHARS = 800         # a FIM completion longer than this is runaway generation
RUN_TIMEOUT = 15

# ---------------------------------------------------------------- parsing (mirror of AiLogic)
FENCE = re.compile(r"^\s{0,3}(`{3,})\s*([A-Za-z0-9_+#.-]*)\s*$")


def parse(src):
    """-> list of ("text", str) | ("code", lang, code, closed)"""
    out, text, code = [], [], []
    in_code, lang, fence_len = False, "", 3

    def flush_text():
        t = "\n".join(text).strip("\n")
        if t.strip():
            out.append(("text", t))
        text.clear()

    for line in src.replace("\r\n", "\n").split("\n"):
        m = FENCE.match(line)
        if not in_code:
            if m:
                flush_text()
                in_code, lang, fence_len = True, m.group(2), len(m.group(1))
                code.clear()
            else:
                text.append(line)
        else:
            if m and not m.group(2) and len(m.group(1)) >= fence_len:
                out.append(("code", lang, "\n".join(code), True))
                in_code = False
                code.clear()
            else:
                code.append(line)
    if in_code:
        out.append(("code", lang, "\n".join(code), False))
    else:
        flush_text()
    return out


def code_blocks(text):
    return [s for s in parse(text) if s[0] == "code" and s[2].strip()]


def prose_of(text):
    return "\n".join(s[1] for s in parse(text) if s[0] == "text").strip()


def strip_fences(src):
    return "\n".join(l for l in src.replace("\r\n", "\n").split("\n") if not FENCE.match(l))


def extract_edit(text):
    """AiLogic.extractEdit: first block, else the answer without fence lines."""
    b = code_blocks(text)
    if b:
        return b[0][2].rstrip("\n")
    return strip_fences(text).strip("\n")


SMALL_CTX = 2048
BLANK_STOP = False  # как Prompts.fimBlankStop: у малого окна вставка обрывается на пустой строке (задаётся в score_all)


def _blank_cut(s):
    """Позиция пустой строки после ведущих переводов строки (как AiLogic.cleanFim) или -1."""
    lead = len(s) - len(s.lstrip("\r\n"))
    return s.find("\n\n", lead)


def clean_fim(out):
    s = out
    for st in FIM_STOPS:
        i = s.find(st)
        if i >= 0:
            s = s[:i]
    if BLANK_STOP:
        i = _blank_cut(s)
        if i >= 0:
            s = s[:i]
    if "```" in s:
        s = strip_fences(s)
    return s.rstrip()


# ---------------------------------------------------------------- syntax / execution helpers
NODE = shutil.which("node")


def _limits():
    try:
        import resource
        resource.setrlimit(resource.RLIMIT_CPU, (RUN_TIMEOUT, RUN_TIMEOUT))
        resource.setrlimit(resource.RLIMIT_FSIZE, (20 << 20, 20 << 20))
    except Exception:
        pass


def _run(cmd, cwd, timeout=RUN_TIMEOUT, limits=True):
    env = {"PATH": os.environ.get("PATH", ""), "HOME": cwd, "LANG": "C.UTF-8", "PYTHONIOENCODING": "utf-8"}
    try:
        p = subprocess.run(cmd, cwd=cwd, env=env, stdin=subprocess.DEVNULL, capture_output=True, timeout=timeout,
                           preexec_fn=_limits if limits else None)
        return p.returncode, (p.stdout + p.stderr).decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return 124, "timeout"
    except Exception as e:  # noqa
        return 125, str(e)


# ---------------------------------------------------------------- pgame (game engine of YfeeCode)
PGAME_PY = os.environ.get("YFEE_PGAME") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..",
                                                       "pygame", "src", "main", "assets", "pygame", "pgame.py")
_PG = []


def pgame_exports():
    """Top-level public names of pgame.py (defs, classes, assignments, imports)."""
    if not _PG:
        import ast
        names = set()
        try:
            tree = ast.parse(open(PGAME_PY, encoding="utf-8").read())
        except Exception:
            tree = ast.parse("")
        for n in tree.body:
            if isinstance(n, (ast.FunctionDef, ast.ClassDef, ast.AsyncFunctionDef)):
                names.add(n.name)
            elif isinstance(n, ast.Assign):
                for t in n.targets:
                    for x in ast.walk(t):
                        if isinstance(x, ast.Name):
                            names.add(x.id)
            elif isinstance(n, (ast.Import, ast.ImportFrom)):
                for a in n.names:
                    names.add((a.asname or a.name).split(".")[0])
        _PG.append(names)
    return _PG[0]


def pgame_unknown(code):
    """Names the code takes from pgame (from pgame import X, pgame.X) that pgame.py does not define; [] when all exist."""
    import ast
    try:
        tree = ast.parse(code)
    except SyntaxError:
        return []
    real, bad = pgame_exports(), []
    for n in ast.walk(tree):
        if isinstance(n, ast.ImportFrom) and n.module == "pgame":
            bad += [a.name for a in n.names if a.name != "*" and a.name not in real]
        elif isinstance(n, ast.Attribute) and isinstance(n.value, ast.Name) and n.value.id == "pgame" and n.attr not in real:
            bad.append(n.attr)
    return bad


def run_pgame(code):
    """Runs a pgame game headless for 90 frames (Game.run is patched to stop); touches are simulated. -> (ok, message)."""
    pre = ("import sys, os\nsys.path.insert(0, %r)\nimport pgame\n_o = pgame.Game.run\n"
           "def _r(self, scene=None, frames=None, hook=None, fixed_dt=None):\n"
           "    def h(g, n):\n        if n == 10: g.fake_touch('down', 100, 700, 1)\n        if n == 14: g.fake_touch('up', 100, 700, 1)\n"
           "        if n == 30: g.fake_touch('down', 300, 700, 2); g.fake_touch('move', 400, 700, 2)\n"
           "        if n == 40: g.fake_touch('up', 400, 700, 2)\n"
           "    return _o(self, scene, frames=90, hook=h, fixed_dt=1 / 60)\n"
           "pgame.Game.run = _r\n") % os.path.abspath(os.path.dirname(PGAME_PY))
    with tempfile.TemporaryDirectory() as d:
        p = os.path.join(d, "game.py")
        with open(p, "w", encoding="utf-8") as f:
            f.write(pre + code + "\n")
        env = {"PATH": os.environ.get("PATH", ""), "HOME": d, "LANG": "C.UTF-8", "PYTHONIOENCODING": "utf-8",
               "SDL_VIDEODRIVER": "dummy", "SDL_AUDIODRIVER": "dummy", "PYGAME_HIDE_SUPPORT_PROMPT": "1"}
        try:
            r = subprocess.run([sys.executable, "-c", "import runpy,sys; sys.argv=['game.py']; runpy.run_path(%r, run_name='__main__')" % p],
                               cwd=d, env=env, stdin=subprocess.DEVNULL, capture_output=True, timeout=60, preexec_fn=_limits)
        except subprocess.TimeoutExpired:
            return False, "timeout"
    if r.returncode == 0:
        return True, ""
    tail = [l for l in (r.stdout + r.stderr).decode("utf-8", "replace").strip().splitlines() if l.strip()]
    return False, (tail[-1][:160] if tail else "exit %d" % r.returncode)


def bracket_balance_ok(code):
    stack, pairs = [], {")": "(", "]": "[", "}": "{"}
    for ch in code:
        if ch in "([{":
            stack.append(ch)
        elif ch in ")]}":
            if not stack or stack.pop() != pairs[ch]:
                return False
    return not stack


def check_py(code):
    with tempfile.TemporaryDirectory() as d:
        p = os.path.join(d, "m.py")
        with open(p, "w", encoding="utf-8") as f:
            f.write(code + "\n")
        rc, out = _run([sys.executable, "-I", "-m", "py_compile", p], d)
        return rc == 0, out.strip().splitlines()[-1] if out.strip() else ""


def check_js(code):
    if NODE is None:
        return bracket_balance_ok(code), "node missing: bracket balance only"
    with tempfile.TemporaryDirectory() as d:
        p = os.path.join(d, "m.js")
        with open(p, "w", encoding="utf-8") as f:
            f.write(code + "\n")
        rc, out = _run([NODE, "--check", p], d, limits=False)
        if rc == 0:
            return True, ""
        lines = [l for l in out.splitlines() if "Error" in l]
        return False, (lines[-1] if lines else out.strip()[:120])


def check_css(code):
    c = re.sub(r"/\*.*?\*/", "", code, flags=re.S)
    if not c.strip():
        return False, "empty"
    if c.count("{") != c.count("}"):
        return False, "braces {} unbalanced"
    for body in re.findall(r"\{([^{}]*)\}", c):
        for decl in [x for x in body.split(";") if x.strip()]:
            if ":" not in decl:
                return False, "bad declaration: " + decl.strip()[:40]
    return True, ""


class _Balance(HTMLParser):
    VOID = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"}
    OPTIONAL = {"p", "li", "dt", "dd", "tr", "td", "th", "thead", "tbody", "tfoot", "option", "colgroup", "html", "body", "head"}

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.stack, self.err, self.scripts, self.styles = [], None, [], []
        self._cur = None

    def handle_starttag(self, tag, attrs):
        if tag in self.VOID:
            return
        self.stack.append(tag)
        if tag in ("script", "style"):
            self._cur = (tag, attrs, [])

    def handle_startendtag(self, tag, attrs):
        pass

    def handle_endtag(self, tag):
        if tag in self.VOID:
            return
        if tag in ("script", "style") and self._cur:
            t, attrs, buf = self._cur
            (self.scripts if t == "script" else self.styles).append((dict(attrs), "".join(buf)))
            self._cur = None
        if tag in self.stack:
            while self.stack:
                top = self.stack.pop()
                if top == tag:
                    return
                if top not in self.OPTIONAL and not self.err:
                    self.err = f"<{top}> is not closed before </{tag}>"
        elif not self.err:
            self.err = f"stray </{tag}>"

    def handle_data(self, data):
        if self._cur:
            self._cur[2].append(data)


def check_html(code):
    p = _Balance()
    try:
        p.feed(code)
        p.close()
    except Exception as e:  # noqa
        return False, "parse error: " + str(e)
    if p.err:
        return False, p.err
    left = [t for t in p.stack if t not in _Balance.OPTIONAL]
    if left:
        return False, "unclosed: " + ",".join(left)
    if p._cur:
        return False, "unclosed <%s>" % p._cur[0]
    for attrs, js in p.scripts:
        if attrs.get("src") or (attrs.get("type") or "").lower() not in ("", "text/javascript", "module"):
            continue
        if js.strip():
            ok, msg = check_js(js)
            if not ok:
                return False, "inline script: " + msg
    for _, css in p.styles:
        ok, msg = check_css(css)
        if not ok and css.strip():
            return False, "inline style: " + msg
    return True, ""


def syntax_ok(lang, code):
    if lang == "python":
        return check_py(code)
    if lang == "js":
        return check_js(code)
    if lang == "html":
        return check_html(code)
    if lang == "css":
        return check_css(code)
    return True, ""


def run_code(spec, code, prefix="", suffix=""):
    """Executes the answer plus asserts. -> (ok, message)."""
    lang = spec["lang"]
    full = prefix + code + suffix
    append = spec.get("append", "")
    with tempfile.TemporaryDirectory() as d:
        if lang == "js":
            if NODE is None:
                return True, "node missing: run skipped"
            p = os.path.join(d, "t.js")
            with open(p, "w", encoding="utf-8") as f:
                f.write(full + "\n" + append)
            rc, out = _run([NODE, p], d, limits=False)
        else:
            if "prepend" in spec:
                body = full
                if spec.get("strip_lines"):
                    body = "\n".join(l for l in body.split("\n") if not re.search(spec["strip_lines"], l))
                script = spec["prepend"] + "\n" + body + "\n" + append
                p = os.path.join(d, "t.py")
            else:
                with open(os.path.join(d, "m.py"), "w", encoding="utf-8") as f:
                    f.write(full + "\n")
                script = "import sys\nsys.path.insert(0, %r)\nfrom m import *\n" % d + append
                p = os.path.join(d, "t.py")
            with open(p, "w", encoding="utf-8") as f:
                f.write(script)
            rc, out = _run([sys.executable, "-I", p], d)
        if rc == 0:
            return True, ""
        tail = [l for l in out.strip().splitlines() if l.strip()]
        err = [l for l in tail if re.search(r"Error|Exception|Failed|assert", l)]
        return False, (err[-1] if err else tail[-1] if tail else "exit %d" % rc)[:140]


# ---------------------------------------------------------------- code comparison (comment tasks)
def _strip_docstrings(tree):
    for n in ast.walk(tree):
        if isinstance(n, (ast.Module, ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)) and n.body:
            b = n.body[0]
            if isinstance(b, ast.Expr) and isinstance(b.value, ast.Constant) and isinstance(b.value.value, str):
                n.body = n.body[1:] or [ast.Pass()]
    return tree


def same_code(lang, orig, new):
    if lang == "python":
        try:
            a = ast.dump(_strip_docstrings(ast.parse(orig)))
            b = ast.dump(_strip_docstrings(ast.parse(new)))
        except SyntaxError:
            return False, "answer does not parse"
        return a == b, "code differs from the original (AST)"

    def norm(s):
        s = re.sub(r"/\*.*?\*/", "", s, flags=re.S)
        s = re.sub(r"(?m)(^|[^:'\"])//[^\n]*", r"\1", s)
        return re.sub(r"\s+", "", s)
    return norm(orig) == norm(new), "code differs from the original"


def count_ru_comments(code):
    n = len(re.findall(r"(?:#|//)[^\n]*[а-яёА-ЯЁ]", code))
    n += len(re.findall(r"/\*[^*]*[а-яёА-ЯЁ][^*]*\*/", code))
    n += len(re.findall(r'(?s)(?:\"\"\"|\'\'\')[^\"\']*?[а-яёА-ЯЁ][^\"\']*?(?:\"\"\"|\'\'\')', code))   # Russian docstrings count as comments
    return n


def comments_text(code):
    """Text of comments (#, //, /* */, <!-- -->): code comments count as language of the answer."""
    parts = re.findall(r"(?:#|//)[^\n]*", code) + re.findall(r"/\*.*?\*/", code, flags=re.S) + re.findall(r"<!--.*?-->", code, flags=re.S)
    return "\n".join(parts)


def russian_share(prose):
    p = re.sub(r"`[^`\n]*`", "", prose)
    p = re.sub(r"\b\w+(?:[._]\w+)+\b|\b\w+\(\)", "", p)   # identifiers like asyncio.gather, my_func, f()
    letters = [c for c in p if c.isalpha()]
    if not letters:
        return 0, 0.0
    cyr = sum(1 for c in letters if "а" <= c.lower() <= "я" or c.lower() == "ё")
    return len(letters), cyr / len(letters)


# ---------------------------------------------------------------- one task
def score_task(task, resp):
    """-> {"checks": [{"name", "ok", "detail"}], "score": 0..1, "passed": bool}"""
    ck = task.get("checks", {})
    kind = task["kind"]
    lang = task.get("lang", "")
    text = resp.get("text", "") or ""
    res = []

    def add(name, ok, detail=""):
        res.append({"name": name, "ok": bool(ok), "detail": "" if ok else detail})

    add("answered", resp.get("ok", True) and text.strip() != "", resp.get("error") or "empty answer")
    if not text.strip():
        return _finish(res)

    if kind == "fim":
        return _score_fim(task, ck, resp, text, res, add)

    segs = parse(text)
    unclosed = any(s[0] == "code" and not s[3] for s in segs)
    add("not_truncated", not unclosed and not resp.get("hit_limit"),
        "unclosed code block" if unclosed else "hit the token limit")
    blocks = code_blocks(text)
    prose = prose_of(text)
    want_code = kind in ("generate",) or (kind == "edit" and task.get("action") != "explain") or \
        any(k in ck for k in ("syntax", "must", "must_any", "forbid", "run", "same_code", "comments_ru", "tests_min", "pgame", "run_pgame"))
    if kind == "chat":
        code = blocks[0][2].rstrip("\n") if blocks else ""
        code_all = "\n".join(b[2] for b in blocks)
    else:
        code = extract_edit(text) if want_code else ""
        code_all = code
    if want_code:
        add("has_code", bool(code.strip()), "no code in the answer")

    fmt = ck.get("format")
    if fmt == "code_only":
        add("one_block", len(blocks) == 1, "%d code blocks, need exactly 1" % len(blocks))
        add("no_prose", len(prose) <= CODE_ONLY_PROSE_MAX, "%d chars of prose outside the block (max %d)" % (len(prose), CODE_ONLY_PROSE_MAX))
    elif fmt == "fix":
        add("one_block", len(blocks) == 1, "%d code blocks, need exactly 1" % len(blocks))
        add("short_prose", len(prose) <= FIX_PROSE_MAX, "%d chars of prose (max %d)" % (len(prose), FIX_PROSE_MAX))
        add("reasons_line", re.search(r"Причин", prose) is not None, "no «Причины: …» line")

    if ck.get("russian"):
        n, share = russian_share(prose + "\n" + comments_text("\n".join(b[2] for b in blocks)))
        need = ck.get("prose_min", 8)
        add("russian", n >= need and share >= 0.5, "prose letters %d (need %d), cyrillic %.0f%% (need 50%%)" % (n, need, share * 100))
    elif ck.get("prose_min"):
        n, _ = russian_share(prose)
        add("prose_min", n >= ck["prose_min"], "prose too short: %d letters" % n)

    if ck.get("syntax") and code.strip():
        ok, msg = syntax_ok(ck["syntax"], code)
        add("syntax_" + ck["syntax"], ok, msg)
    elif ck.get("syntax"):
        add("syntax_" + ck["syntax"], False, "no code")

    for rx in ck.get("must", []):
        add("must:" + rx, re.search(rx, code_all, re.M) is not None, "not found in the code")
    for group in ck.get("must_any", []):
        add("must_any:" + "|".join(group), any(re.search(r, code_all, re.M) for r in group), "none found")
    for rx in ck.get("forbid", []):
        add("forbid:" + rx, re.search(rx, code_all, re.M) is None, "forbidden pattern present in the code")
    for rx in ck.get("must_text", []):
        add("must_text:" + rx, re.search(rx, text, re.M) is not None, "not found in the answer")

    if ck.get("pgame") and code.strip():
        miss = pgame_unknown(code)
        add("pgame_names", not miss, "unknown pgame names: " + ", ".join(miss[:6]))
    if ck.get("run_pgame") and code.strip():
        ok, msg = run_pgame(code)
        add("run_pgame", ok, msg)
    elif ck.get("run_pgame"):
        add("run_pgame", False, "no code")
    if ck.get("same_code") and code.strip():
        ok, msg = same_code(lang, task["code"], code)
        add("same_code", ok, msg)
    if ck.get("comments_ru"):
        n = count_ru_comments(code)
        add("comments_ru", n >= ck["comments_ru"], "%d Russian comments, need %d" % (n, ck["comments_ru"]))
    if ck.get("tests_min"):
        n = len(re.findall(r"^\s*(?:async\s+)?def test_\w*", code, re.M))
        add("tests_min", n >= ck["tests_min"], "%d tests, need %d" % (n, ck["tests_min"]))
    if ck.get("run") and code.strip():
        ok, msg = run_code(ck["run"], code)
        add("run", ok, msg)
    elif ck.get("run"):
        add("run", False, "no code")
    return _finish(res)


def _score_fim(task, ck, resp, text, res, add):
    mid = clean_fim(text)
    stopped_by_blank = BLANK_STOP and _blank_cut(text) >= 0
    add("fim_stopped", not resp.get("hit_limit") or stopped_by_blank, "did not stop on its own (hit the token limit)")
    add("fim_nonempty", mid.strip() != "", "empty completion")
    add("fim_no_markup", "```" not in text and "<|" not in mid, "fences or special tokens in the answer")
    add("fim_short", len(mid) <= FIM_MAX_CHARS, "%d chars, looks like runaway generation" % len(mid))
    full = task["prefix"] + mid + task["suffix"]
    if ck.get("syntax"):
        ok, msg = syntax_ok(ck["syntax"], full)
        add("syntax_" + ck["syntax"], ok, msg)
    for rx in ck.get("must", []):
        add("must:" + rx, re.search(rx, mid, re.M) is not None, "not found in the completion")
    for rx in ck.get("forbid", []):
        add("forbid:" + rx, re.search(rx, mid, re.M) is None, "forbidden pattern present")
    if ck.get("run"):
        ok, msg = run_code(ck["run"], full)
        add("run", ok, msg)
    return _finish(res)


def _finish(res):
    ok = sum(1 for r in res if r["ok"])
    return {"checks": res, "score": ok / len(res) if res else 0.0, "passed": ok == len(res)}


# ---------------------------------------------------------------- whole run
def load_jsonl(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(l) for l in f if l.strip()]


def score_all(tasks, answers, ctx=4096):
    global BLANK_STOP
    BLANK_STOP = ctx <= SMALL_CTX
    by_id = {}
    for a in answers:
        by_id.setdefault(a["id"], []).append(a)
    rows = []
    for t in tasks:
        reps = by_id.get(t["id"], [])
        if not reps:
            continue
        scored = []
        for a in reps:
            s = score_task(t, a)
            s.update(rep=a.get("rep", 0), tokens=a.get("tokens", 0), ms=a.get("ms", 0), tok_s=a.get("tok_s", 0))
            scored.append(s)
        fails = {}
        for s in scored:
            for c in s["checks"]:
                if not c["ok"]:
                    fails.setdefault(c["name"], [c["detail"], 0])[1] += 1
        rows.append({
            "id": t["id"], "cat": t["cat"], "kind": t["kind"],
            "score": sum(s["score"] for s in scored) / len(scored),
            "pass_rate": sum(1 for s in scored if s["passed"]) / len(scored),
            "reps": len(scored),
            "fails": [{"check": k, "detail": v[0], "count": v[1]} for k, v in fails.items()],
            "tokens": sum(s["tokens"] for s in scored) / len(scored),
            "ms": sum(s["ms"] for s in scored) / len(scored),
            "runs": scored,
        })
    cats = {}
    for r in rows:
        c = cats.setdefault(r["cat"], {"n": 0, "score": 0.0, "pass": 0.0})
        c["n"] += 1
        c["score"] += r["score"]
        c["pass"] += r["pass_rate"]
    for c in cats.values():
        c["score"] = 100.0 * c["score"] / c["n"]
        c["pass"] = 100.0 * c["pass"] / c["n"]
    n = len(rows)
    speeds = sorted(a["tok_s"] for a in answers if a.get("tok_s", 0) > 0 and a.get("tokens", 0) >= 20)
    return {
        "overall_score": 100.0 * sum(r["score"] for r in rows) / n if n else 0.0,
        "overall_pass": 100.0 * sum(r["pass_rate"] for r in rows) / n if n else 0.0,
        "tasks": n, "categories": cats, "rows": rows,
        "tok_s": speeds[len(speeds) // 2] if speeds else 0.0,   # median: robust to CPU contention
        "avg_tokens": sum(a.get("tokens", 0) for a in answers) / len(answers) if answers else 0,
        "truncated": sum(1 for a in answers if a.get("hit_limit")),
        "answers": len(answers),
    }


def format_report(res, model=""):
    L = []
    if model:
        L.append("Модель: " + model)
    L.append("%-18s %-7s %-9s %6s %6s  %s" % ("задача", "кат.", "тип", "балл", "pass", "причины провала"))
    for r in res["rows"]:
        why = "; ".join("%s: %s%s" % (f["check"][:28], f["detail"][:70], " (x%d)" % f["count"] if r["reps"] > 1 else "") for f in r["fails"][:3])
        L.append("%-18s %-7s %-9s %5.0f%% %5.0f%%  %s" % (r["id"], r["cat"], r["kind"], r["score"] * 100, r["pass_rate"] * 100, why))
    L.append("")
    L.append("%-8s %4s %8s %8s" % ("категория", "n", "балл", "pass"))
    for k, c in sorted(res["categories"].items()):
        L.append("%-9s %4d %7.1f%% %7.1f%%" % (k, c["n"], c["score"], c["pass"]))
    L.append("ИТОГО: балл %.1f%%, полных проходов %.1f%% (%d задач), %.1f ток/с, в среднем %.0f ток/ответ, упёрлись в лимит: %d из %d"
             % (res["overall_score"], res["overall_pass"], res["tasks"], res["tok_s"], res["avg_tokens"], res["truncated"], res["answers"]))
    return "\n".join(L)


def main(argv):
    import argparse
    ap = argparse.ArgumentParser()
    ap.add_argument("tasks")
    ap.add_argument("answers")
    ap.add_argument("--model", default="")
    ap.add_argument("--out", default="")
    ap.add_argument("--ids", default="")
    ap.add_argument("--cats", default="")
    a = ap.parse_args(argv)
    with open(a.tasks, encoding="utf-8") as f:
        tasks = json.load(f)
    if a.ids:
        tasks = [t for t in tasks if t["id"] in a.ids.split(",")]
    if a.cats:
        tasks = [t for t in tasks if t["cat"] in a.cats.split(",")]
    res = score_all(tasks, load_jsonl(a.answers))
    print(format_report(res, a.model))
    if a.out:
        os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
        with open(a.out, "w", encoding="utf-8") as f:
            json.dump(res, f, ensure_ascii=False, indent=1)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
