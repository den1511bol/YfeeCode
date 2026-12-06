#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Local quality evaluation of the AI assistant: PromptDump -> llm_eval -> score. Developer: @yfeeeee

Examples:
  python3 tools/ai/eval/run_eval.py --model 1.5b
  python3 tools/ai/eval/run_eval.py --model 0.5b --cats web,fim --reps 2
  python3 tools/ai/eval/run_eval.py --model 1.5b --ids py_prime,tg_fsm --greedy
  python3 tools/ai/eval/run_eval.py --model 1.5b --rescore /tmp/ai/eval/runs/<run>/answers.jsonl

Env: YFEE_MODELS_DIR (default /tmp/ai/models; files q05.gguf, q15.gguf, q4b.gguf, q7b.gguf), YFEE_EVAL_DIR (default /tmp/ai/eval).
Results: <eval dir>/results/<time>-<model>.json, raw answers: <eval dir>/runs/<time>-<model>/answers.jsonl.
The system prompt is not stored here: PromptDump takes it from Prompts.kt, so edit Prompts.kt and rerun.
"""
import argparse
import datetime
import hashlib
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", "..", ".."))
sys.path.insert(0, HERE)
import score  # noqa: E402

# 3b/4b: tier "3B" of the app is Qwen3-4B-Instruct-2507 (Qwen2.5-Coder-3B is research-only licensed); 7b: Qwen2.5-Coder-7B
MODELS = {"0.5b": "q05.gguf", "1.5b": "q15.gguf", "3b": "q4b.gguf", "4b": "q4b.gguf", "7b": "q7b.gguf"}


def sh(cmd, **kw):
    return subprocess.run(cmd, check=True, **kw)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--model", default="1.5b", choices=sorted(MODELS))
    ap.add_argument("--model-path", default="", help="explicit GGUF path (overrides the file taken from --model)")
    ap.add_argument("--cats", default="", help="categories: web,python,tgbot,heroku,fim (comma separated)")
    ap.add_argument("--kinds", default="", help="kinds: chat,edit,generate,fim")
    ap.add_argument("--ids", default="", help="task ids, comma separated")
    ap.add_argument("--reps", type=int, default=1, help="repeats per task (sampling is not seeded)")
    ap.add_argument("--greedy", action="store_true", help="temperature 0: deterministic, but not the app settings")
    ap.add_argument("--ctx", type=int, default=4096)
    ap.add_argument("--threads", type=int, default=4)
    ap.add_argument("--tasks", default=os.path.join(HERE, "tasks.json"))
    ap.add_argument("--rescore", default="", help="score an existing answers.jsonl instead of running the model")
    ap.add_argument("--tag", default="", help="suffix for the result file name")
    ap.add_argument("--quiet", action="store_true", help="do not print the per-task table")
    a = ap.parse_args()

    eval_dir = os.environ.get("YFEE_EVAL_DIR", "/tmp/ai/eval")
    models_dir = os.environ.get("YFEE_MODELS_DIR", "/tmp/ai/models")
    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    name = a.model + ("-" + a.tag if a.tag else "")
    run_dir = os.path.join(eval_dir, "runs", f"{stamp}-{name}")
    os.makedirs(run_dir, exist_ok=True)
    os.makedirs(os.path.join(eval_dir, "results"), exist_ok=True)

    # regenerate tasks.json when the source is newer
    src = os.path.join(HERE, "tasks_src.py")
    if os.path.exists(src) and (not os.path.exists(a.tasks) or os.path.getmtime(src) > os.path.getmtime(a.tasks)) \
            and a.tasks == os.path.join(HERE, "tasks.json"):
        sh([sys.executable, src])
    with open(a.tasks, encoding="utf-8") as f:
        tasks = json.load(f)
    if a.ids:
        want = a.ids.split(",")
        missing = [i for i in want if i not in {t["id"] for t in tasks}]
        if missing:
            sys.exit("unknown task ids: " + ",".join(missing))
        tasks = [t for t in tasks if t["id"] in want]
    if a.cats:
        tasks = [t for t in tasks if t["cat"] in a.cats.split(",")]
    if a.kinds:
        tasks = [t for t in tasks if t["kind"] in a.kinds.split(",")]
    if not tasks:
        sys.exit("no tasks selected")

    if a.rescore:
        answers_path = a.rescore
    else:
        tasks_path = os.path.join(run_dir, "tasks.json")
        with open(tasks_path, "w", encoding="utf-8") as f:
            json.dump(tasks, f, ensure_ascii=False)
        pd = subprocess.run([os.path.join(HERE, "build_promptdump.sh")], check=True, capture_output=True, text=True).stdout.strip().splitlines()[-1]
        prompts_path = os.path.join(run_dir, "prompts.jsonl")
        refused_path = os.path.join(run_dir, "refused.txt")
        with open(prompts_path, "wb") as f:
            p = subprocess.run([pd, tasks_path, str(a.ctx), refused_path], stdout=f, stderr=subprocess.PIPE)
        if p.returncode != 0:
            sys.exit("PromptDump failed:\n" + p.stderr.decode("utf-8", "replace"))
        binary = subprocess.run([os.path.join(HERE, "build_eval.sh"), "static"], check=True, capture_output=False,
                                stdout=subprocess.PIPE, text=True).stdout.strip().splitlines()[-1]
        model_path = a.model_path or os.path.join(models_dir, MODELS[a.model])
        answers_path = os.path.join(run_dir, "answers.jsonl")
        cmd = [binary, "--model", model_path, "--in", prompts_path, "--out", answers_path,
               "--ctx", str(a.ctx), "--threads", str(a.threads), "--reps", str(a.reps)]
        if a.greedy:
            cmd.append("--greedy")
        print("running %d tasks x %d reps on %s ..." % (len(tasks), a.reps, a.model), flush=True)
        with open(os.path.join(run_dir, "llm_eval.log"), "w") as log:
            rc = subprocess.run(cmd, stderr=log).returncode
        if rc != 0:
            sys.exit("llm_eval failed (rc=%d), see %s/llm_eval.log" % (rc, run_dir))

    answers = score.load_jsonl(answers_path)
    # задачи, которые приложение отклонило бы (TOO_BIG), модели не отправлялись: считаются проваленными
    refused_file = os.path.join(os.path.dirname(answers_path), "refused.txt")
    if os.path.exists(refused_file):
        with open(refused_file, encoding="utf-8") as rf:
            for tid in [x for x in rf.read().split() if x]:
                for rep in range(a.reps):
                    answers.append({"id": tid, "rep": rep, "ok": False, "error": "app refuses (code too big for the window)",
                                    "text": "", "ms": 0, "tokens": 0, "tok_s": 0, "hit_limit": False})
    res = score.score_all(tasks, answers, ctx=a.ctx)
    prompts_kt = os.path.join(ROOT, "app/src/main/java/dev/yfeeeee/yfeecode/ai/Prompts.kt")
    try:
        with open(prompts_kt, "rb") as f:
            res["prompts_sha1"] = hashlib.sha1(f.read()).hexdigest()[:10]
    except OSError:
        res["prompts_sha1"] = ""
    res["meta"] = {"model": a.model, "reps": a.reps, "greedy": a.greedy, "ctx": a.ctx, "threads": a.threads,
                   "time": stamp, "answers": answers_path, "filter": {"cats": a.cats, "kinds": a.kinds, "ids": a.ids}}
    out_path = os.path.join(eval_dir, "results", f"{stamp}-{name}.json")
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(res, f, ensure_ascii=False, indent=1)
    if a.quiet:
        print("ИТОГО: балл %.1f%%, полных проходов %.1f%%, %.1f ток/с" % (res["overall_score"], res["overall_pass"], res["tok_s"]))
    else:
        print(score.format_report(res, a.model))
    print("результат:", out_path)


if __name__ == "__main__":
    main()
