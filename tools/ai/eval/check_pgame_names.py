#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Names from the pgame scaffolds in Prompts.kt must exist in pgame.py; scaffold code must compile and run headless.
Developer: @yfeeeee.   Run: python3 tools/ai/eval/check_pgame_names.py"""
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
sys.path.insert(0, HERE)
import score  # noqa: E402

PROMPTS = os.path.join(ROOT, "app/src/main/java/dev/yfeeeee/yfeecode/ai/Prompts.kt")
PGDIR = os.path.join(ROOT, "pygame/src/main/assets/pygame")


def scaffolds():
    src = open(PROMPTS, encoding="utf-8").read()
    out = {}
    for name in ("SCAFFOLD_GAME", "SCAFFOLD_GAME_SHORT"):
        m = re.search(r'val %s = """(.*?)"""' % name, src, re.S)
        out[name] = m.group(1)
    return out


def main():
    bad = 0
    real = score.pgame_exports()
    for name, text in scaffolds().items():
        code = re.search(r"```python\n(.*?)```", text, re.S).group(1)
        ok, msg = score.check_py(code)
        miss = score.pgame_unknown(code)
        # words from the prose (Joystick, TileMap, Body, Camera, record ...) must exist too
        prose = re.sub(r"```.*?```", "", text, flags=re.S)
        words = [w for w in re.findall(r"\b([A-Z][A-Za-z]+|record|sfx|pixel_art)\b(?=\(|,|\.| |$)", prose)
                 if w in ("Joystick", "TouchButton", "TileMap", "Body", "Camera", "Particles", "Scene", "record")]
        miss += [w for w in words if w not in real]
        # headless run
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "g.py")
            open(p, "w", encoding="utf-8").write(code.replace(".run(Play())", ".run(Play(), frames=120, fixed_dt=1/60)"))
            env = dict(os.environ, SDL_VIDEODRIVER="dummy", SDL_AUDIODRIVER="dummy", PYTHONPATH=PGDIR)
            r = subprocess.run([sys.executable, p], cwd=d, env=env, capture_output=True, timeout=60)
        run_ok = r.returncode == 0
        print("%-22s syntax=%s unknown=%s run=%s %s" % (name, ok, miss or "-", run_ok, "" if run_ok else r.stderr.decode()[-300:]))
        bad += (not ok) + len(miss) + (not run_ok)
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    main()
