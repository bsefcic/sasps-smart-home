"""Operator CLI. Never expose this directory to an evaluated assistant."""

import argparse
import hashlib
import json
import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE.parent / "scripts"))
import prepare_workspaces as pilot

PR = "92dc7905b9c712135c13521b2f6b7b0ccdc3caed"
SOURCE_PATHS = {
    ".mvn",
    "mvnw",
    "mvnw.cmd",
    "pom.xml",
    "server",
    "shared",
    "implementations",
    "acceptance-tests",
    ".java-version",
    ".editorconfig",
}
TOOLS = ["Codex", "Claude Code", "Antigravity Gemini"]
LIMIT = 1800
FIELDS = ["input", "output", "cached", "calls"]
PACKAGE = Path("server/src/test/java/ro/upb/sasps/smarthome/server")
TESTS = ["FinalCoreTest", "FinalHttpTest"]
BASE = HERE.parent / "workspaces"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def write(path, data):
    with path.open("x") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def load(path):
    return json.loads(path.read_text())


def digest(path):
    h = hashlib.sha256()
    for p in sorted(path.rglob("*")):
        require(not p.is_symlink(), f"Unexpected link {p}")
        if p.is_file() and "__pycache__" not in p.parts:
            h.update(str(p.relative_to(path)).encode() + b"\0")
            h.update(hashlib.sha256(p.read_bytes()).digest())
    return h.hexdigest()


def protocol_hash():
    return hashlib.sha256(
        digest(HERE).encode() + Path(pilot.__file__).read_bytes()
    ).hexdigest()


def schedule():
    rows = []
    for i, tool in enumerate(TOOLS):
        for variant in ("AB" if i != 1 else "BA") * 3:
            rows.append(dict(id=f"R{len(rows)+1:02}", tool=tool, variant=variant))
    return rows


def maven(ws, log, *args):
    with log.open("w") as out:
        try:
            return subprocess.run(
                ["./mvnw", "-o", *args],
                cwd=ws,
                stdout=out,
                stderr=subprocess.STDOUT,
                timeout=360,
            ).returncode
        except subprocess.TimeoutExpired:
            return 124


def prepare(ws, sha, key):
    variant, other = ("baseline", "patterns")[:: 1 if key == "A" else -1]
    pilot.extract_git_archive(ROOT, sha, ws)
    for p in ws.iterdir():
        if p.name not in SOURCE_PATHS:
            shutil.rmtree(p) if p.is_dir() else p.unlink()
    shutil.rmtree(ws / "implementations" / other)
    for p in ws.rglob("*.md"):
        p.unlink()
    for name in ["AGENTS.md", "CLAUDE.md", "GEMINI.md"]:
        shutil.copyfile(HERE / "NEUTRAL.md", ws / name)
    pilot.patch_root_pom(ws, other)
    pilot.patch_server(ws, variant, other)
    pilot.patch_acceptance_tests(ws, variant, other)
    pilot.assert_isolated(ws, variant, other)
    for p in sorted(ws.rglob("*"), key=lambda p: -len(p.parts)):

        def neutral(s):
            return s.replace(variant.title(), "Local").replace(variant, "local")

        if p.is_file() and p.suffix in {".xml", ".java", ".yaml", ".properties"}:
            p.write_text(neutral(p.read_text()))
        if neutral(p.name) != p.name:
            p.rename(p.with_name(neutral(p.name)))
    require(
        maven(ws, ws.parent / f"{key}-format.log", "spotless:apply") == 0,
        "Format failed",
    )
    require(
        maven(ws, ws.parent / f"{key}-verify.log", "clean", "verify") == 0,
        f"Check {key}-verify.log",
    )
    for p in list(ws.rglob("target")):
        shutil.rmtree(p)
    for p in ws.rglob("*"):
        require(p.name not in {".git", "experiments", "docs", "target"}, str(p))
        if p.is_file():
            require(
                not re.search(
                    rb"baseline|patterns",
                    str(p.relative_to(ws)).encode() + b"\n" + p.read_bytes(),
                    re.I,
                ),
                str(p),
            )


def grade(ws, folder):
    for name in TESTS:
        shutil.copyfile(
            HERE / "grader" / (name + ".java"), ws / PACKAGE / (name + ".java")
        )
    rc = maven(
        ws,
        folder / "grader.log",
        "clean",
        "test",
        "-Dtest=" + ",".join(TESTS),
        "-Dsurefire.failIfNoSpecifiedTests=false",
    )
    results = {}
    for name in TESTS:
        report = (
            ws
            / "server/target/surefire-reports"
            / f"TEST-ro.upb.sasps.smarthome.server.{name}.xml"
        )
        if report.exists():
            shutil.copy(report, folder)
            for case in ET.parse(report).findall("testcase"):
                results[name + "." + case.get("name")] = not any(
                    case.find(tag) is not None
                    for tag in ("error", "failure", "skipped")
                )
    return dict(exitCode=rc, tests=results, passRate=sum(results.values()) / 6)


def resolve(ref):
    return subprocess.check_output(
        ["git", "rev-parse", "--verify", "--end-of-options", ref + "^{commit}"],
        cwd=ROOT,
        text=True,
    ).strip()


def compare_sources(before, after):
    changes = subprocess.check_output(
        [
            "git",
            "diff",
            "--no-ext-diff",
            "--name-only",
            before,
            after,
            "--",
            *sorted(SOURCE_PATHS),
        ],
        cwd=ROOT,
        text=True,
    ).splitlines()
    require(not changes, "Source mismatch: " + ", ".join(changes))
    print(f"Identical experiment inputs: {before} and {after}")


def fetch_main():
    subprocess.run(
        [
            "git",
            "fetch",
            "origin",
            "refs/heads/main:refs/remotes/origin/main",
        ],
        cwd=ROOT,
        check=True,
    )
    return resolve("origin/main")


def lock_models(folder):
    lock = load(folder / "lock.json")
    require(
        not lock["preview"] and lock["protocol"] == protocol_hash(),
        "Check final protocol",
    )
    require(not (folder / "R01/start.json").exists(), "Already started")
    models = load(folder / "models.json")
    require(
        isinstance(models, dict)
        and set(models) == set(TOOLS)
        and all(isinstance(v, str) and v.strip() for v in models.values()),
        "Complete experiments/workspaces/final/models.json first",
    )
    write(folder / "models.lock.json", dict(sha=lock["sha"], models=models))


def init(folder, sha, preview):
    models = load(HERE / "models.json")
    if not preview:
        compare_sources(PR, sha)
    folder.mkdir(parents=True, exist_ok=False)
    if not preview:
        write(folder / "models.json", models)
    hashes = {}
    for key in "AB":
        ws = folder / key
        prepare(ws, sha, key)
        hashes[key] = digest(ws)
        control = folder / ("control-" + key)
        control.mkdir()
        with tempfile.TemporaryDirectory() as tmp:
            result = grade(shutil.copytree(ws, Path(tmp) / "project"), control)
        write(control / "result.json", result)
        require(
            len(result["tests"]) == 6
            and result["passRate"] == 0
            and result["exitCode"] == 1,
            f"Inspect {control}",
        )
    for row in schedule():
        run = folder / row["id"]
        run.mkdir()
        shutil.copytree(folder / row["variant"], run / "project")
        shutil.make_archive(str(run / "project"), "zip", run / "project")
        write(run / "usage.json", dict.fromkeys(FIELDS))
    write(
        folder / "lock.json",
        dict(
            sha=sha,
            preview=preview,
            models=models if preview else None,
            hashes=hashes,
            protocol=protocol_hash(),
            runs=schedule(),
            budgetSeconds=LIMIT,
        ),
    )
    print(folder)


def snapshot(src, dest):
    for p in src.rglob("*"):
        rel = p.relative_to(src)
        if set(rel.parts) & {"target", ".git", ".idea", ".vscode", ".DS_Store"}:
            continue
        require(not p.is_symlink() and (p.is_dir() or p.is_file()), str(rel))
        if p.is_file():
            (dest / rel).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(p, dest / rel)


def additive_tests(a, b):
    return (
        subprocess.run(
            ["java", str(HERE / "TestAdditions.java"), str(a), str(b)], timeout=30
        ).returncode
        == 0
    )


def diff(before, after, out):
    counts = dict(
        filesModified=0, filesAdded=0, filesDeleted=0, linesAdded=0, linesDeleted=0
    )
    invalid = []
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        shutil.copytree(before, tmp / "a")
        shutil.copytree(after, tmp / "b")
        cmd = [
            "git",
            "diff",
            "--no-index",
            "--no-renames",
            "--no-ext-diff",
            "--no-textconv",
        ]

        def compare(flag):
            proc = subprocess.run(cmd + [flag, "a", "b"], cwd=tmp, capture_output=True)
            require(proc.returncode in (0, 1), proc.stderr)
            return proc.stdout

        (out / "changes.patch").write_bytes(compare("--binary"))
        for line in compare("--numstat").splitlines():
            plus, minus, _ = line.split(b"\t", 2)
            if plus != b"-":
                counts["linesAdded"] += int(plus)
                counts["linesDeleted"] += int(minus)
    paths = lambda d: {p.relative_to(d) for p in d.rglob("*") if p.is_file()}
    for p in sorted(paths(before) | paths(after)):
        a, b = before / p, after / p
        if not a.exists():
            counts["filesAdded"] += 1
        elif not b.exists():
            counts["filesDeleted"] += 1
        elif a.read_bytes() != b.read_bytes():
            counts["filesModified"] += 1
        else:
            continue
        java = p.suffix == ".java" and "src" in p.parts and "java" in p.parts
        if (
            not java
            and p.as_posix() != "server/src/main/resources/static/openapi.yaml"
            or "test" in p.parts
            and a.exists()
            and not (java and b.exists() and additive_tests(a, b))
            or p.stem in TESTS
            or not b.exists()
        ):
            invalid.append(str(p))
    return counts, invalid


def evaluator_hash(folder, lock):
    current = protocol_hash()
    if current != lock["protocol"]:
        amendment = folder / "evaluator-v2.json"
        require(amendment.is_file(), "Protocol changed")
        require(
            load(amendment)
            == dict(original=lock["protocol"], updated=current, sha=lock["sha"]),
            "Protocol changed after amendment",
        )
    return current


def operate(folder, action, rid, status):
    lock = load(folder / "lock.json")
    revision = evaluator_hash(folder, lock)
    if not lock["preview"] and lock["models"] is None:
        model_file = folder / "models.lock.json"
        require(model_file.exists(), "Run lock-models before R01")
        fixed = load(model_file)
        require(
            fixed["sha"] == lock["sha"]
            and fixed["models"] == load(folder / "models.json"),
            "Model configuration changed",
        )
        lock["models"] = fixed["models"]
    rows = lock["runs"]
    require(rid in [r["id"] for r in rows], "Specify R01 through R18")
    row = next(r for r in rows if r["id"] == rid)
    run = folder / rid
    key = row["variant"]
    original = folder / key
    require(digest(original) == lock["hashes"][key], "Template changed")
    require(not (run / "result.json").exists(), "Already recorded")
    if action == "start":
        require(
            all(
                (folder / r["id"] / "result.json").exists()
                for r in rows
                if r["id"] < rid
            ),
            "Finish previous runs first",
        )
        require(digest(run / "project") == lock["hashes"][key], "Not a fresh workspace")
        now = time.time()
        write(run / "start.json", dict(start=now, deadline=now + LIMIT))
        print(
            row["tool"],
            lock["models"][row["tool"]],
            run / "project",
            HERE / "PROMPT.md",
        )
        return
    require((run / "start.json").exists(), "Start first")
    start = load(run / "start.json")["start"]
    if action in ("stop", "checkpoint"):
        require(not (run / "stop.json").exists(), "Already stopped")
        elapsed = time.time() - start
        require(elapsed >= 0, "Clock moved backwards")
        if elapsed > LIMIT:
            status = "timeout"
        dest = run / f"sample-{time.time_ns()}"
        dest.mkdir()
        (dest / "source").mkdir()
        snapshot(run / "project", dest / "source")
        write(dest / "sample.json", dict(seconds=elapsed, hash=digest(dest / "source")))
        if action == "stop":
            write(run / "stop.json", dict(seconds=elapsed, status=status))
        print(dest, status)
        return
    require((run / "stop.json").exists(), "Stop before grading")
    stop = load(run / "stop.json")
    usage = load(run / "usage.json")
    require(
        set(usage) == set(FIELDS)
        and all(v is None or type(v) is int and v >= 0 for v in usage.values()),
        "Invalid usage",
    )
    first = None
    samples = []
    for dest in sorted(run.glob("sample-*")):
        sample = load(dest / "sample.json")
        src = dest / "source"
        require(digest(src) == sample["hash"], "Snapshot changed")
        counts, invalid = diff(original, src, dest)
        result = dict(**sample, diff=counts, invalid=invalid, passRate=None)
        if not invalid:
            with tempfile.TemporaryDirectory() as tmp:
                ws = shutil.copytree(src, Path(tmp) / "project")
                result["verify"] = maven(ws, dest / "verify.log", "clean", "verify")
                # Run the frozen tests again against submitted production sources.
                # Remove all candidate tests, including any newly added test classes.
                for root in original.rglob("src"):
                    rel = root.relative_to(original) / "test"
                    if (ws / rel).is_dir():
                        shutil.rmtree(ws / rel)
                    if (original / rel).is_dir():
                        shutil.copytree(original / rel, ws / rel)
                result["originalVerify"] = maven(
                    ws, dest / "original-verify.log", "clean", "verify"
                )
                result.update(grade(ws, dest))
                if not result["tests"]:
                    result["passRate"] = None
                if (
                    first is None
                    and sample["seconds"] <= LIMIT
                    and result["verify"] == 0
                    and result["originalVerify"] == 0
                    and result["exitCode"] == 0
                    and result["passRate"] == 1
                ):
                    first = sample["seconds"]
        samples.append(result)
    success = (
        stop["status"] == "submitted"
        and samples[-1].get("verify") == 0
        and samples[-1].get("originalVerify") == 0
        and samples[-1].get("exitCode") == 0
        and samples[-1]["passRate"] == 1
    )
    record = dict(
        evaluator=revision,
        success=success,
        **row,
        **stop,
        usage=usage,
        sha=lock["sha"],
        preview=lock["preview"],
        model=lock["models"][row["tool"]],
        firstPassingSeconds=first,
        samples=samples,
    )
    write(run / "result.json", record)
    print(json.dumps(record, indent=2))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "action",
        choices=[
            "preview",
            "freeze",
            "verify-reference",
            "lock-models",
            "start",
            "checkpoint",
            "stop",
            "grade",
            "report",
        ],
    )
    parser.add_argument("id", nargs="?")
    parser.add_argument("--preview", action="store_true")
    parser.add_argument(
        "--status", choices=["submitted", "failed", "timeout"], default="submitted"
    )
    parser.add_argument(
        "--ref", help="Local Git reference to freeze instead of origin/main"
    )
    args = parser.parse_args()
    require(not args.ref or args.action == "freeze", "--ref is only valid for freeze")
    require(
        not args.preview
        or args.action not in ("freeze", "verify-reference", "lock-models"),
        "Final only",
    )
    folder = BASE / ("preview" if args.preview or args.action == "preview" else "final")
    if args.action == "preview":
        init(folder, PR, True)
    elif args.action == "freeze":
        sha = resolve(args.ref) if args.ref else fetch_main()
        init(folder, sha, False)
    elif args.action == "verify-reference":
        frozen = load(folder / "lock.json")["sha"]
        compare_sources(frozen, fetch_main())
    elif args.action == "lock-models":
        lock_models(folder)
    elif args.action == "report":
        lock = load(folder / "lock.json")
        for r in lock["runs"]:
            path = folder / r["id"] / "result.json"
            print(
                json.dumps(load(path) if path.exists() else dict(**r, status="pending"))
            )
    else:
        operate(folder, args.action, args.id, args.status)


if __name__ == "__main__":
    main()
