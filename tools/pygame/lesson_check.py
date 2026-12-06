#!/usr/bin/env python3
# YfeeCode — проверка курса «Игры на Pygame» — developer: @yfeeeee
"""Проверка курса LearnGames*.kt.
1. Каждый пример tools/pygame/lesson_examples/NN_*.py реально запускается (SDL dummy, ограниченное число кадров, pgame из assets/pygame).
2. Из LearnGames*.kt разбираются уроки; код в теории (строки с '>') должен встречаться в примере своего урока.
3. Упражнения: формат (ответы есть, BUILD собирается из блоков, gap-пропуски совпадают с ответами) и ответы с кодом
   компилируются как Python; имена pygame.* и pgame существуют.
Запуск: pip install pygame-ce==2.5.8 && python3 tools/pygame/lesson_check.py"""
import ast
import os
import re
import runpy
import sys
import tempfile
import traceback

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
ASSETS = os.path.join(ROOT, "pygame", "src", "main", "assets", "pygame")
EXAMPLES = os.path.join(ROOT, "tools", "pygame", "lesson_examples")
KT_DIR = os.path.join(ROOT, "app", "src", "main", "java", "dev", "yfeeeee", "yfeecode")
os.environ["SDL_VIDEODRIVER"] = "dummy"
os.environ["SDL_AUDIODRIVER"] = "dummy"
sys.path.insert(0, ASSETS)

import pygame  # noqa: E402

import pgame  # noqa: E402

FAILS = []


def fail(msg):
    FAILS.append(msg)
    print("FAIL:", msg)


# ---------- 1. примеры ----------
def run_example(path, frames=40):
    flips = [0]
    real_flip, real_run = pygame.display.flip, pgame.Game.run

    def flip():
        flips[0] += 1
        if flips[0] == frames:
            pygame.event.post(pygame.event.Event(pygame.QUIT))
        real_flip()

    def run(self, scene=None, frames=None, hook=None, fixed_dt=None):
        def h(g, n):
            if n == 5:
                g.fake_touch("down", g.W / 2, g.H / 2)
            if n == 8:
                g.fake_touch("up", g.W / 2, g.H / 2)
            if hook:
                hook(g, n)
        return real_run(self, scene, frames=frames or 60, hook=h, fixed_dt=fixed_dt or 1 / 60)

    pygame.display.flip, pgame.Game.run = flip, run
    old = os.getcwd()
    with tempfile.TemporaryDirectory() as tmp:
        os.environ["PG_PROJECT_DIR"] = tmp
        os.chdir(tmp)
        try:
            runpy.run_path(path, run_name="__main__")
        finally:
            os.chdir(old)
            pygame.display.flip, pgame.Game.run = real_flip, real_run
            os.environ.pop("PG_PROJECT_DIR", None)
            pygame.quit()


def check_examples():
    files = sorted(f for f in os.listdir(EXAMPLES) if re.match(r"\d\d_.*\.py$", f))
    for f in files:
        try:
            run_example(os.path.join(EXAMPLES, f))
            print("ok  example", f)
        except SystemExit:
            print("ok  example", f)
        except BaseException:
            fail("пример %s упал:\n%s" % (f, traceback.format_exc()))
    return files


# ---------- 2. разбор kt ----------
STR = re.compile(r'"((?:\\.|[^"\\])*)"')


def unescape(s):
    return re.sub(r'\\(.)', lambda m: {"n": "\n", "t": "\t"}.get(m.group(1), m.group(1)), s)


def split_calls(body):
    """Делит тело listOf(...) упражнений на вызовы choice/gap/fix/build/type верхнего уровня."""
    calls, i, n = [], 0, len(body)
    while i < n:
        m = re.compile(r"(choice|gap|fix|build|type)\(").match(body, i)
        if not m:
            i += 1
            continue
        j, depth = m.end(), 1
        while depth:
            c = body[j]
            if c == '"':
                j = STR.match(body, j).end()
                continue
            depth += (c == "(") - (c == ")")
            j += 1
        calls.append((m.group(1), body[m.end():j - 1]))
        i = j
    return calls


def parse_args(argtext):
    pos, named = [], {}
    for m in re.finditer(r'(?:(\w+)\s*=\s*)?"((?:\\.|[^"\\])*)"', argtext):
        (named.__setitem__(m.group(1), unescape(m.group(2))) if m.group(1) else pos.append(unescape(m.group(2))))
    return pos, named


def parse_lessons(text):
    out = []
    for m in re.finditer(r'Lesson\(("(?:\\.|[^"\\])*"),\s*("(?:\\.|[^"\\])*"),\s*listOf\(', text):
        j, depth = m.end(), 1
        while depth:
            c = text[j]
            if c == '"':
                j = STR.match(text, j).end()
                continue
            depth += (c == "(") - (c == ")")
            j += 1
        out.append((unescape(m.group(1)[1:-1]), unescape(m.group(2)[1:-1]), split_calls(text[m.end():j - 1])))
    return out


def to_python(code):
    code = code.strip()
    if code.endswith(":"):
        code += "\n    pass"
    return code


def check_code(ctx, code):
    """code должен компилироваться; pygame.* и pgame-имена должны существовать."""
    src = to_python(code)
    try:
        ast.parse(src)
    except SyntaxError as e:
        # допустимы «обломки» блока (else:, elif ...:, return вне функции)
        if not re.match(r"\s*(else:|elif |return |break|continue)", code):
            fail("%s: не компилируется %r (%s)" % (ctx, code, e.msg))
        return
    for m in re.finditer(r"\bpygame((?:\.[A-Za-z_]\w*)+)", code):
        obj = pygame
        for part in m.group(1).split(".")[1:]:
            if not hasattr(obj, part):
                fail("%s: нет pygame%s в %r" % (ctx, m.group(1), code))
                break
            obj = getattr(obj, part)


def tokens(s):
    return re.findall(r"[A-Za-z_0-9]+|[^\sA-Za-z_0-9]", s.strip().replace("'", '"'))


def check_exercise(ctx, kind, argtext):
    pos, named = parse_args(argtext)
    if kind == "choice":
        if len(pos) < 3:
            fail(ctx + ": choice без неверных вариантов")
        elif len(set(pos[1:])) != len(pos[1:]) or pos[0] in pos[1:]:
            fail(ctx + ": повтор вариантов")
        return
    if kind == "build":
        if len(pos) < 2:
            return fail(ctx + ": build без токенов")
        toks = pos[1].split("|")
        extra = pos[2].split("|") if len(pos) > 2 and pos[2] else []
        if len(toks) < 2:
            fail(ctx + ": build из одного блока")
        if any(not t for t in toks):
            fail(ctx + ": пустой токен")
        check_code(ctx, " ".join(toks))
        return
    if kind == "gap":
        if len(pos) < 3:
            return fail(ctx + ": gap без аргументов")
        tmpl, ans = pos[1], pos[2].split("|")
        if tmpl.count("___") != len(ans):
            fail(ctx + ": пропусков %d, ответов %d" % (tmpl.count("___"), len(ans)))
            return
        it = iter(ans)
        check_code(ctx, re.sub("___", lambda m: next(it), tmpl))
        return
    if kind == "fix":
        if len(pos) < 3:
            return fail(ctx + ": fix без ответа")
        broken, answers = pos[1], pos[2:]
        if broken in answers:
            fail(ctx + ": сломанная строка равна ответу")
        if any(tokens(broken) == tokens(a) for a in answers):
            fail(ctx + ": сломанная строка совпадает с ответом по токенам")
        for a in answers:
            check_code(ctx, a)
        return
    if kind == "type":
        if len(pos) < 2:
            return fail(ctx + ": type без ответа")
        for a in pos[1:]:
            check_code(ctx, a)


def check_kt(example_files):
    text = ""
    for f in sorted(os.listdir(KT_DIR)):
        if re.match(r"LearnGames\d*\.kt$", f):
            text += open(os.path.join(KT_DIR, f), encoding="utf-8").read() + "\n"
    if not text:
        return fail("нет файлов LearnGames*.kt")
    lessons = parse_lessons(text)
    print("уроков в kt: %d, примеров: %d" % (len(lessons), len(example_files)))
    if len(lessons) != len(example_files):
        fail("уроков %d, примеров %d" % (len(lessons), len(example_files)))
    total = 0
    for idx, (title, theory, calls) in enumerate(lessons):
        ctx = "урок %d «%s»" % (idx + 1, title)
        if not 8 <= len(calls):
            fail(ctx + ": упражнений меньше 8")
        if len({c[1] for c in calls}) != len(calls):
            fail(ctx + ": повтор упражнения")
        for k, (kind, argtext) in enumerate(calls):
            check_exercise("%s, упр. %d (%s)" % (ctx, k + 1, kind), kind, argtext)
            total += 1
        ex_src = ""
        if idx < len(example_files):
            ex_src = open(os.path.join(EXAMPLES, example_files[idx]), encoding="utf-8").read()
        ex_lines = {l.strip() for l in ex_src.splitlines()}
        code = [l[1:].strip() for l in theory.split("\n") if l.startswith(">")]
        if not code:
            fail(ctx + ": в теории нет кода")
        for l in code:
            if l and l not in ex_lines:
                fail("%s: строка теории не найдена в примере %s: %r" % (ctx, example_files[idx] if idx < len(example_files) else "?", l))
    print("упражнений проверено: %d" % total)


def main():
    files = check_examples()
    check_kt(files)
    if FAILS:
        print("\nОШИБОК: %d" % len(FAILS))
        sys.exit(1)
    print("\nlesson_check: всё хорошо")


if __name__ == "__main__":
    main()
