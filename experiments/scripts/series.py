"""One independent ordered queue per CLI."""

import argparse
import concurrent.futures
import threading
import json
import re
import hashlib
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "final"))
import run

CANCEL = threading.Event()
ROOT = run.BASE / "final"
BINS = run.BASE / "bin"
APPS = {
    "codex": ("Codex", "codex", "gpt-6.3-astra", "Astra 6.3 Medium"),
    "claude": ("Claude Code", "claude", "claude-opus-5-5", "Opus 5.5 Medium"),
    "antigravity": (
        "Antigravity Gemini",
        "agy",
        "gemini-4-neon-medium",
        "Gemini Neon Medium",
    ),
}
LABEL = {"A": "Baseline", "B": "Patterns"}


def binary(app):
    name = APPS[app][1]
    options = [BINS / name, Path.home() / ".local/bin" / name]
    if app == "codex":
        options.append(
            Path(
                "/Applications/ChatGPT.app/Contents/Resources/codex-cli/CodexCLI.app/Contents/MacOS/codex"
            )
        )
    for path in options:
        if path.is_file() and os.access(path, os.X_OK):
            return str(path)
    return shutil.which(name)


def check(app):
    run.require(
        Path("/usr/bin/sandbox-exec").is_file() and sys.platform == "darwin",
        "Automatic grading requires the tested macOS sandbox",
    )
    subprocess.run(
        ["/usr/libexec/java_home", "-F", "-v", "21"],
        stdout=subprocess.DEVNULL,
        check=True,
    )
    exe = binary(app)
    run.require(exe, f"Missing {APPS[app][1]} CLI")
    args = {
        "codex": ["login", "status"],
        "claude": ["auth", "status"],
        "antigravity": ["models"],
    }[app]
    p = subprocess.run(
        [exe, *args], capture_output=True, text=True, timeout=40, cwd=run.BASE
    )
    ready = p.returncode == 0
    if app == "claude":
        ready = ready and json.loads(p.stdout).get("loggedIn") is True
    if app == "antigravity":
        ready = ready and any(
            line.split()[:1] == [APPS[app][2]] for line in p.stdout.splitlines()
        )
    run.require(ready, f"{app}: check model or run ./experiment login {app}")
    return exe


def queue(app):
    lock = run.load(ROOT / "lock.json")
    run.evaluator_hash(ROOT, lock)
    fixed = run.load(ROOT / "models.lock.json")
    tool, _, _, label = APPS[app]
    run.require(
        fixed["sha"] == lock["sha"]
        and fixed["models"] == run.load(ROOT / "models.json")
        and fixed["models"][tool] == label,
        "Unexpected model lock",
    )
    run.require(
        lock["runs"] == run.schedule() and lock["budgetSeconds"] == run.LIMIT,
        "Unexpected schedule",
    )
    return [r for r in lock["runs"] if r["tool"] == tool]


def groups(app, rows):
    for row in rows:
        path = run.BASE / "series" / app / LABEL[row["variant"]] / row["id"]
        path.parent.mkdir(parents=True, exist_ok=True)
        target = ROOT / row["id"]
        if not path.is_symlink():
            path.symlink_to(
                os.path.relpath(target, path.parent), target_is_directory=True
            )
        run.require(path.resolve() == target.resolve(), "Unexpected shortcut")


def command(app, exe, prompt):
    model = APPS[app][2]
    if app == "codex":
        return [
            exe,
            "exec",
            "--json",
            "--skip-git-repo-check",
            "--ignore-user-config",
            "--sandbox",
            "workspace-write",
            "-m",
            model,
            "-c",
            'model_reasoning_effort="medium"',
            prompt,
        ]
    if app == "claude":
        return [
            exe,
            "-p",
            prompt,
            "--model",
            model,
            "--effort",
            "medium",
            "--output-format",
            "stream-json",
            "--verbose",
            "--no-session-persistence",
            "--permission-mode",
            "acceptEdits",
            "--tools",
            "Read,Edit,Write,Glob,Grep,Bash",
        ]
    return [
        exe,
        "--no-server",
        "--sandbox",
        "--model",
        model,
        "--output-format",
        "stream-json",
        "-p",
        prompt,
    ]


def count(v):
    return v if type(v) is int and v >= 0 else None


def read_usage(app, stream):
    """Retain numeric counters only. A CLI turn is not necessarily a model call."""
    data = {}
    ids = set()
    ok = False
    thread = None
    for line in stream:
        try:
            e = json.loads(line)
        except (ValueError, UnicodeError):
            continue
        if not isinstance(e, dict):
            continue
        kind = e.get("type") or e.get("event")
        if app == "codex":
            if kind == "thread.started":
                thread = e.get("thread_id")
            if kind == "turn.completed":
                data = e.get("usage") or {}
                ok = True
            if kind == "turn.failed":
                ok = False
        elif app == "claude":
            if kind == "assistant":
                mid = (e.get("message") or {}).get("id")
                if mid:
                    ids.add(mid)
            if kind == "result":
                data = e.get("usage") or {}
                ok = e.get("subtype") == "success" and not e.get("is_error")
        elif kind == "result":
            result = e.get("result") or {}
            data = result.get("usage") or {}
            ok = result.get("status") in ("SUCCESS", "COMPLETED", "OK")
    raw = {k: v for k, v in data.items() if count(v) is not None}
    usage = dict(
        input=raw.get("input_tokens"),
        output=raw.get("output_tokens"),
        cached=raw.get("cached_input_tokens"),
        calls=None,
    )
    if app == "claude":
        usage["calls"] = len(ids) or None
        usage["cached"] = raw.get("cache_read_input_tokens")
        if usage["input"] is not None:
            usage["input"] += sum(
                raw.get(k, 0)
                for k in ("cache_creation_input_tokens", "cache_read_input_tokens")
            )
    if app == "antigravity":
        usage["cached"] = raw.get("cache_read_tokens")
    if (
        app == "codex"
        and isinstance(thread, str)
        and re.fullmatch("[a-f0-9-]{36}", thread)
    ):
        home = Path(os.environ.get("CODEX_HOME", Path.home() / ".codex"))
        logs = list((home / "sessions").glob("*/*/*/*-" + thread + ".jsonl"))
        if len(logs) == 1:
            with logs[0].open("rb") as f:
                totals = set()
                for line in f:
                    if b'"token_count"' not in line:
                        continue
                    try:
                        p = json.loads(line)["payload"]
                    except (ValueError, KeyError):
                        continue
                    if p.get("type") == "token_count":
                        n = ((p.get("info") or {}).get("total_token_usage") or {}).get(
                            "total_tokens"
                        )
                        if count(n) and n > 0:
                            totals.add(n)
                if totals and raw.get("input_tokens", 0) + raw.get(
                    "output_tokens", 0
                ) == max(totals):
                    usage["calls"] = len(totals)
    return ok, usage, raw


def invoke(cmd, work, stream, errors, limit):
    p = subprocess.Popen(
        cmd,
        cwd=work,
        stdin=subprocess.DEVNULL,
        stdout=stream,
        stderr=errors,
        start_new_session=True,
    )
    try:
        deadline = time.monotonic() + limit
        while not CANCEL.is_set():
            left = deadline - time.monotonic()
            if left <= 0:
                raise subprocess.TimeoutExpired(cmd, limit)
            try:
                return p.wait(timeout=min(0.5, left))
            except subprocess.TimeoutExpired:
                pass
        raise KeyboardInterrupt
    except (subprocess.TimeoutExpired, KeyboardInterrupt):
        try:
            os.killpg(p.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        p.wait()
        if isinstance(sys.exception(), KeyboardInterrupt):
            raise
        return None


def grade(d):
    # Restrict automatic grading on macOS to the disposable build and offline dependencies.
    cmd = [sys.executable, "-B", str(run.HERE / "run.py"), "grade", d.name]
    env = {
        k: os.environ[k]
        for k in ("PATH", "HOME", "TMPDIR", "JAVA_HOME", "LANG", "USER", "LC_ALL")
        if k in os.environ
    }
    env.update(GIT_CONFIG_GLOBAL="/dev/null", GIT_CONFIG_NOSYSTEM="1")
    if sys.platform == "darwin":
        env["JAVA_HOME"] = subprocess.check_output(
            ["/usr/libexec/java_home", "-v", "21"], text=True
        ).strip()
        env["PATH"] = env["JAVA_HOME"] + "/bin:" + env["PATH"]
        env["JAVA_TOOL_OPTIONS"] = "-Djava.net.preferIPv4Stack=true"
        profile = Path(__file__).with_name("grade.sb")
        cmd = [
            "/usr/bin/sandbox-exec",
            "-D",
            f"HOME_DIR={Path.home()}",
            "-D",
            f"TMP_DIR={Path(tempfile.gettempdir()).resolve()}",
            "-D",
            f"REPO={run.ROOT}",
            "-D",
            f"DEST={d}",
            "-f",
            str(profile),
            *cmd,
        ]
    with (d / "evaluation.log").open("a") as out:
        subprocess.run(
            cmd, env=env, cwd=run.ROOT, stdout=out, stderr=subprocess.STDOUT, check=True
        )
    result = run.load(d / "result.json")
    print(d.name, "PASS" if result["success"] else "FAIL", result["usage"], flush=True)


def trial(app, exe, row):
    d = ROOT / row["id"]
    lock = run.load(ROOT / "lock.json")
    key = row["variant"]
    run.require(
        not (d / "start.json").exists(),
        f"{d.name}: already started, inspect before continuing",
    )
    run.require(
        run.digest(ROOT / key) == run.digest(d / "project") == lock["hashes"][key],
        "Workspace changed",
    )
    run.require(
        run.load(d / "usage.json") == dict.fromkeys(run.FIELDS),
        "Usage already recorded",
    )
    queue(app)
    cmd = command(app, exe, (run.HERE / "PROMPT.md").read_text())
    with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryFile() as stream, tempfile.TemporaryFile() as errors:
        # Never pass the experiment folder, role, ID or parent Git checkout to a CLI.
        work = shutil.copytree(d / "project", Path(tmp) / "project")
        start = time.time()
        run.write(d / "start.json", dict(start=start, deadline=start + run.LIMIT))
        print(app, d.name, "started", flush=True)
        t = time.monotonic()
        rc = -1
        interrupted = False
        try:
            rc = invoke(cmd, work, stream, errors, run.LIMIT)
        except (KeyboardInterrupt, OSError) as exc:
            interrupted = True
            print(d.name, type(exc).__name__, flush=True)
        seconds = time.monotonic() - t
        sample = d / f"sample-{time.time_ns()}"
        sample.mkdir()
        (sample / "source").mkdir()
        run.snapshot(work, sample / "source")
        run.write(
            sample / "sample.json",
            dict(seconds=seconds, hash=run.digest(sample / "source")),
        )
        stream.seek(0)
        try:
            ok, usage, raw = read_usage(app, stream)
        except (ValueError, AttributeError, OSError, TypeError):
            ok, usage, raw = False, dict.fromkeys(run.FIELDS), {}
        status = (
            "timeout"
            if rc is None or seconds > run.LIMIT
            else "submitted" if rc == 0 and ok else "failed"
        )
        run.write(
            d / "usage-evidence.json",
            dict(
                model=APPS[app][2],
                usage=usage,
                raw=raw,
                exitCode=rc,
                elapsed=seconds,
                mode="CLI",
                runner=hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
            ),
        )
        run.write(d / "usage.tmp", usage)
        (d / "usage.tmp").replace(d / "usage.json")
        run.write(d / "stop.json", dict(seconds=seconds, status=status))
    grade(d)
    run.require(
        not interrupted and status != "failed",
        f"{d.name}: CLI failed. Series paused, check credentials or model.",
    )


def series(app, action):
    run.require(sys.platform != "win32", "Automatic series require macOS")
    rows = queue(app)
    groups(app, rows)
    pending = [r for r in rows if not (ROOT / r["id"] / "result.json").exists()]
    print(app, "pending:", *[r["id"] for r in pending], flush=True)
    if action == "list" or not pending:
        return
    import fcntl

    with (ROOT / f".{app}.lock").open("a") as f:
        fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
        exe = check(app)
        if action == "check":
            print(app, "CLI ready", flush=True)
            return
        for row in pending:
            if CANCEL.is_set():
                break
            d = ROOT / row["id"]
            if (d / "result.json").exists():
                continue
            if (d / "stop.json").exists():
                run.require(
                    (d / "usage-evidence.json").exists(),
                    f"{d.name}: inspect manual submission",
                )
                grade(d)
            else:
                trial(app, exe, row)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=[*APPS, "all", "list", "check", "login"])
    parser.add_argument("app", nargs="?", choices=APPS)
    args = parser.parse_args()
    if args.action == "login":
        run.require(args.app and binary(args.app), "Specify an installed CLI")
        cmd = ["auth", "login"] if args.app == "claude" else ["login"]
        return subprocess.call([binary(args.app), *cmd])
    run.require(
        not args.app or args.action in ("list", "check"), "Unexpected extra application"
    )
    apps = (
        [args.action] if args.action in APPS else [args.app] if args.app else list(APPS)
    )
    signal.signal(signal.SIGINT, lambda *_: CANCEL.set())
    signal.signal(signal.SIGTERM, lambda *_: CANCEL.set())
    failed = False
    with concurrent.futures.ThreadPoolExecutor(max_workers=len(apps)) as pool:
        tasks = {pool.submit(series, a, args.action): a for a in apps}
        for task in concurrent.futures.as_completed(tasks):
            try:
                task.result()
            except (Exception, SystemExit) as exc:
                print(tasks[task], str(exc), file=sys.stderr)
                failed = True
    return int(failed or CANCEL.is_set())


if __name__ == "__main__":
    sys.exit(main())
