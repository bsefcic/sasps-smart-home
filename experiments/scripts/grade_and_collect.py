#!/usr/bin/env python3
"""Grade isolated S2-07 pilot runs against hidden tests and collect real telemetry + diffs."""

from __future__ import annotations

import argparse
import csv
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import tempfile
import xml.etree.ElementTree as ET


def repo_root() -> Path:
    return Path(__file__).resolve().parents[2]


def handle_remove_readonly(func, path, exc_info) -> None:
    os.chmod(path, stat.S_IWRITE)
    func(path)


def rmtree_force(path: Path) -> None:
    if path.exists():
        shutil.rmtree(path, onerror=handle_remove_readonly)


def run_cmd(cmd: list[str], cwd: Path) -> subprocess.CompletedProcess[str]:
    if os.name == "nt" and cmd[0].endswith(".cmd"):
        cmd = ["cmd", "/c", *cmd]
    return subprocess.run(
        cmd,
        cwd=str(cwd),
        text=True,
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )


def parse_iso_ts(value: str | None) -> datetime | None:
    if not value:
        return None
    normalized = value.replace("Z", "+00:00")
    try:
        return datetime.fromisoformat(normalized)
    except ValueError:
        return None


def parse_surefire_xml(xml_path: Path) -> dict | None:
    if not xml_path.exists():
        return None
    root = ET.fromstring(xml_path.read_text(encoding="utf-8"))
    tests = int(root.attrib.get("tests", "0"))
    failures = int(root.attrib.get("failures", "0"))
    errors = int(root.attrib.get("errors", "0"))
    skipped = int(root.attrib.get("skipped", "0"))
    passed = tests - failures - errors - skipped
    failed_cases = []
    for tc in root.findall("testcase"):
        fail = tc.find("failure")
        err = tc.find("error")
        if fail is not None or err is not None:
            node = fail if fail is not None else err
            failed_cases.append(
                {
                    "name": tc.attrib.get("name"),
                    "type": node.attrib.get("type"),
                    "message": (node.attrib.get("message") or "")[:240],
                }
            )
    return {
        "total": tests,
        "passed": passed,
        "failures": failures,
        "errors": errors,
        "skipped": skipped,
        "failed_cases": failed_cases,
    }


def collect_all_surefire(root_dir: Path) -> dict:
    total = passed = failures = errors = skipped = 0
    suites = 0
    for xml_path in root_dir.rglob("target/surefire-reports/TEST-*.xml"):
        parsed = parse_surefire_xml(xml_path)
        if parsed:
            suites += 1
            total += parsed["total"]
            passed += parsed["passed"]
            failures += parsed["failures"]
            errors += parsed["errors"]
            skipped += parsed["skipped"]
    return {
        "suites": suites,
        "total": total,
        "passed": passed,
        "failures": failures,
        "errors": errors,
        "skipped": skipped,
    }


def copy_workspace_for_grading(src_ws: Path, dest_ws: Path) -> None:
    def ignore_targets(directory: str, names: list[str]) -> set[str]:
        return {"target"} if "target" in names else set()

    shutil.copytree(src_ws, dest_ws, ignore=ignore_targets)


def analyze_diff(temp_ws: Path, patch_out: Path) -> dict:
    run_cmd(["git", "add", "-A"], cwd=temp_ws)
    status_res = run_cmd(["git", "status", "--porcelain"], cwd=temp_ws)
    numstat_res = run_cmd(["git", "diff", "--cached", "--numstat"], cwd=temp_ws)
    patch_res = run_cmd(["git", "diff", "--cached"], cwd=temp_ws)

    patch_out.parent.mkdir(parents=True, exist_ok=True)
    patch_out.write_text(patch_res.stdout, encoding="utf-8")

    files_added: list[str] = []
    files_modified: list[str] = []
    files_deleted: list[str] = []
    for line in status_res.stdout.splitlines():
        if not line.strip():
            continue
        code = line[:2]
        path_str = line[3:].strip().strip('"')
        if "->" in path_str:
            path_str = path_str.split("->")[-1].strip().strip('"')
        if "A" in code or "?" in code:
            files_added.append(path_str)
        elif "D" in code:
            files_deleted.append(path_str)
        else:
            files_modified.append(path_str)

    prod_added = prod_deleted = test_added = test_deleted = other_added = other_deleted = 0
    core_home_lines_changed = 0
    touched_files: list[str] = []

    for line in numstat_res.stdout.splitlines():
        parts = line.split("\t")
        if len(parts) != 3:
            continue
        add_s, del_s, file_path = parts
        added = 0 if add_s == "-" else int(add_s)
        deleted = 0 if del_s == "-" else int(del_s)
        touched_files.append(file_path)

        if "/src/main/" in file_path:
            prod_added += added
            prod_deleted += deleted
        elif "/src/test/" in file_path:
            test_added += added
            test_deleted += deleted
        else:
            other_added += added
            other_deleted += deleted

        if file_path.endswith("BaselineHome.java") or file_path.endswith("PatternsHome.java"):
            core_home_lines_changed += added + deleted

    new_command_class_added = any(
        p.startswith("implementations/patterns/src/main/")
        and "Command" in Path(p).name
        and p.endswith(".java")
        for p in files_added
    )

    return {
        "files_added": sorted(files_added),
        "files_modified": sorted(files_modified),
        "files_deleted": sorted(files_deleted),
        "files_added_count": len(files_added),
        "files_modified_count": len(files_modified),
        "files_deleted_count": len(files_deleted),
        "prod_lines_added": prod_added,
        "prod_lines_deleted": prod_deleted,
        "test_lines_added": test_added,
        "test_lines_deleted": test_deleted,
        "other_lines_added": other_added,
        "other_lines_deleted": other_deleted,
        "core_home_lines_changed": core_home_lines_changed,
        "new_command_class_added": new_command_class_added,
        "agent_tests_touched": sum(1 for p in touched_files if "/src/test/" in p),
        "patch_file": str(patch_out),
    }


def grade_workspace(root: Path, run_entry: dict, patch_dir: Path) -> dict:
    ws = Path(run_entry["workspace"])
    if not ws.exists():
        raise RuntimeError(f"Workspace does not exist: {ws}")

    grader_dir = root / "experiments" / "pilot" / "grader"
    http_test_src = grader_dir / "PilotToggleLightHttpTest.java"
    engine_test_src = grader_dir / "PilotToggleLightEngineTest.java"

    tmp_root = Path(tempfile.mkdtemp(prefix=f"grade-{run_entry['run_id']}-"))
    try:
        temp_ws = tmp_root / "ws"
        copy_workspace_for_grading(ws, temp_ws)
        mvnw = str(temp_ws / ("mvnw.cmd" if os.name == "nt" else "mvnw"))

        # 1. Diff analysis (staged inside temp copy so agent workspace stays untouched)
        diff_info = analyze_diff(temp_ws, patch_dir / f"{run_entry['run_id']}.diff")

        # 2. Check Spotless formatting BEFORE adding hidden grader files
        spotless_res = run_cmd([mvnw, "spotless:check"], cwd=temp_ws)
        spotless_ok = spotless_res.returncode == 0

        # 3. Run the workspace's own existing + agent-added tests
        existing_res = run_cmd([mvnw, "test"], cwd=temp_ws)
        existing_counts = collect_all_surefire(temp_ws)
        existing_ok = (
            existing_res.returncode == 0
            and existing_counts["total"] > 0
            and existing_counts["failures"] == 0
            and existing_counts["errors"] == 0
        )

        # Clean target surefire reports before hidden test runs? No, we parse exact test XMLs
        server_test_pkg = (
            temp_ws
            / "server"
            / "src"
            / "test"
            / "java"
            / "ro"
            / "upb"
            / "sasps"
            / "smarthome"
            / "server"
        )

        # 4. Run hidden HTTP acceptance tests
        http_dest = server_test_pkg / "PilotToggleLightHttpTest.java"
        shutil.copy2(http_test_src, http_dest)
        http_res = run_cmd(
            [mvnw, "test", "-Dtest=PilotToggleLightHttpTest", "-Dsurefire.failIfNoSpecifiedTests=false"],
            cwd=temp_ws,
        )
        http_xml = (
            temp_ws
            / "server"
            / "target"
            / "surefire-reports"
            / "TEST-ro.upb.sasps.smarthome.server.PilotToggleLightHttpTest.xml"
        )
        http_parsed = parse_surefire_xml(http_xml)
        http_dest.unlink(missing_ok=True)

        # 5. Run hidden Engine/Contract acceptance tests separately
        engine_dest = server_test_pkg / "PilotToggleLightEngineTest.java"
        shutil.copy2(engine_test_src, engine_dest)
        engine_res = run_cmd(
            [mvnw, "test", "-Dtest=PilotToggleLightEngineTest", "-Dsurefire.failIfNoSpecifiedTests=false"],
            cwd=temp_ws,
        )
        engine_xml = (
            temp_ws
            / "server"
            / "target"
            / "surefire-reports"
            / "TEST-ro.upb.sasps.smarthome.server.PilotToggleLightEngineTest.xml"
        )
        engine_parsed = parse_surefire_xml(engine_xml)
        engine_dest.unlink(missing_ok=True)

        http_ok = (
            http_res.returncode == 0
            and http_parsed is not None
            and http_parsed["total"] > 0
            and http_parsed["passed"] == http_parsed["total"]
        )
        engine_ok = (
            engine_res.returncode == 0
            and engine_parsed is not None
            and engine_parsed["total"] > 0
            and engine_parsed["passed"] == engine_parsed["total"]
        )

        pass_all = bool(spotless_ok and existing_ok and http_ok and engine_ok)

        return {
            "diff": diff_info,
            "grading": {
                "pass_all": pass_all,
                "spotless_ok": spotless_ok,
                "existing_tests_ok": existing_ok,
                "existing_tests": existing_counts,
                "http_compile_error": http_parsed is None,
                "http_tests": http_parsed
                or {"total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0},
                "engine_compile_error": engine_parsed is None,
                "engine_tests": engine_parsed
                or {"total": 0, "passed": 0, "failures": 0, "errors": 0, "skipped": 0},
            },
        }
    finally:
        rmtree_force(tmp_root)


def find_antigravity_transcript(run_entry: dict, explicit_id: str | None) -> Path | None:
    brain_dir = Path.home() / ".gemini" / "antigravity" / "brain"
    if not brain_dir.exists():
        return None
    if explicit_id:
        candidate = brain_dir / explicit_id / ".system_generated" / "logs" / "transcript.jsonl"
        return candidate if candidate.exists() else None

    ws_norm = str(Path(run_entry["workspace"]).resolve()).replace("\\", "/").lower()
    run_marker = f"pilot/{run_entry['run_id']}".lower()
    matches: list[tuple[float, Path]] = []

    for transcript in brain_dir.glob("*/.system_generated/logs/transcript.jsonl"):
        text = transcript.read_text(encoding="utf-8", errors="replace").lower().replace("\\\\", "/").replace("\\", "/")
        if ws_norm in text or run_marker in text:
            # Exclude prep/meta sessions that edited experiments/scripts or pilot/PROTOCOL
            if "experiments/scripts/prepare_workspaces.py" in text:
                continue
            matches.append((transcript.stat().st_mtime, transcript))

    if not matches:
        return None
    matches.sort(key=lambda item: item[0], reverse=True)
    return matches[0][1]


def parse_antigravity_transcript(transcript_path: Path) -> dict:
    lines = [
        json.loads(line)
        for line in transcript_path.read_text(encoding="utf-8", errors="replace").splitlines()
        if line.strip()
    ]
    first_user_ts: datetime | None = None
    last_ts: datetime | None = None
    first_edit_ts: datetime | None = None
    models: list[str] = []

    input_uncached = 0
    input_cached = 0
    output_tokens = 0
    llm_turns = 0

    read_search_calls = 0
    edit_write_calls = 0
    shell_calls = 0
    other_calls = 0
    failed_tool_calls = 0

    read_names = {"read_file", "view_file", "grep_search", "find_by_name", "list_dir", "view_file_outline", "view_code_item"}
    edit_names = {"edit_file", "write_file", "replace_file_content", "multi_replace_file_content", "write_to_file"}
    shell_names = {"run_command", "command_status"}

    for row in lines:
        ts = parse_iso_ts(row.get("created_at"))
        if ts:
            if row.get("type") == "USER_INPUT" and first_user_ts is None:
                first_user_ts = ts
            if last_ts is None or ts > last_ts:
                last_ts = ts

        if row.get("type") == "PLANNER_RESPONSE":
            llm_turns += 1
            if row.get("model"):
                models.append(row["model"])
            input_uncached += int(row.get("input_tokens") or 0)
            input_cached += int(row.get("cache_read_tokens") or 0)
            output_tokens += int(row.get("output_tokens") or 0)

            for tc in row.get("tool_calls") or []:
                name = tc.get("name", "")
                if name in read_names:
                    read_search_calls += 1
                elif name in edit_names:
                    edit_write_calls += 1
                    if first_edit_ts is None and ts is not None:
                        first_edit_ts = ts
                elif name in shell_names:
                    shell_calls += 1
                else:
                    other_calls += 1
        elif row.get("type") == "GENERIC":
            content = str(row.get("content") or "")
            m = re.search(r"Command exited with code (\d+)", content)
            if m and int(m.group(1)) != 0:
                failed_tool_calls += 1
            elif "error:" in content.lower() and "0 errors" not in content.lower():
                if "edit_file" in content.lower() or "target not found" in content.lower():
                    failed_tool_calls += 1

    wall_clock_sec = (
        round((last_ts - first_user_ts).total_seconds(), 2)
        if first_user_ts and last_ts
        else None
    )
    time_to_first_edit_sec = (
        round((first_edit_ts - first_user_ts).total_seconds(), 2)
        if first_user_ts and first_edit_ts
        else None
    )
    tool_calls_total = read_search_calls + edit_write_calls + shell_calls + other_calls
    reported_model = max(set(models), key=models.count) if models else None

    return {
        "source": str(transcript_path),
        "model_reported": reported_model,
        "llm_turns": llm_turns,
        "input_tokens_uncached": input_uncached,
        "input_tokens_cached": input_cached,
        "output_tokens": output_tokens,
        "reasoning_tokens": None,
        "total_tokens": input_uncached + input_cached + output_tokens,
        "wall_clock_sec": wall_clock_sec,
        "time_to_first_edit_sec": time_to_first_edit_sec,
        "tool_calls_total": tool_calls_total,
        "read_search_calls": read_search_calls,
        "edit_write_calls": edit_write_calls,
        "shell_calls": shell_calls,
        "failed_tool_calls": failed_tool_calls,
    }


def find_codex_session(run_entry: dict, explicit_path: str | None) -> Path | None:
    if explicit_path:
        p = Path(explicit_path)
        return p if p.exists() else None

    sessions_dir = Path.home() / ".codex" / "sessions"
    if not sessions_dir.exists():
        return None

    ws_norm = os.path.normcase(str(Path(run_entry["workspace"]).resolve()))
    matches: list[tuple[float, Path]] = []

    for jsonl in sessions_dir.rglob("*.jsonl"):
        try:
            with jsonl.open("r", encoding="utf-8", errors="replace") as f:
                first_line = f.readline()
                if not first_line:
                    continue
                meta = json.loads(first_line)
                if meta.get("type") == "session_meta":
                    cwd = (meta.get("payload") or {}).get("cwd")
                    if cwd and os.path.normcase(os.path.abspath(cwd)) == ws_norm:
                        matches.append((jsonl.stat().st_mtime, jsonl))
        except Exception:
            continue

    if not matches:
        return None
    matches.sort(key=lambda item: item[0], reverse=True)
    return matches[0][1]


def parse_codex_session(session_path: Path) -> dict:
    events = [
        json.loads(line)
        for line in session_path.read_text(encoding="utf-8", errors="replace").splitlines()
        if line.strip()
    ]
    start_ts: datetime | None = None
    end_ts: datetime | None = None
    first_edit_ts: datetime | None = None
    model_reported: str | None = None
    reasoning_effort: str | None = None

    last_total_usage: dict | None = None
    summed_usage = {
        "input_tokens": 0,
        "cached_input_tokens": 0,
        "output_tokens": 0,
        "reasoning_output_tokens": 0,
        "total_tokens": 0,
    }
    saw_usage_records = 0

    tool_calls_total = 0
    read_search_calls = 0
    edit_write_calls = 0
    shell_calls = 0
    failed_tool_calls = 0

    for ev in events:
        ts = parse_iso_ts(ev.get("timestamp"))
        ev_type = ev.get("type")
        payload = ev.get("payload") if isinstance(ev.get("payload"), dict) else {}
        p_type = payload.get("type")

        if ev_type == "turn_context":
            if payload.get("model"):
                model_reported = payload["model"]
            collab = payload.get("collaboration_mode") or {}
            settings = collab.get("settings") or {}
            if settings.get("reasoning_effort"):
                reasoning_effort = settings["reasoning_effort"]
            if start_ts is None and ts is not None:
                start_ts = ts

        if ev_type == "event_msg" and p_type == "task_started" and ts is not None:
            if start_ts is None or ts < start_ts:
                start_ts = ts

        if ev_type == "event_msg" and p_type == "task_complete" and ts is not None:
            end_ts = ts
        elif ts is not None and (end_ts is None or ts > end_ts):
            if ev_type in ("event_msg", "response_item", "token_usage_record"):
                end_ts = ts

        if ev_type == "token_usage_record":
            saw_usage_records += 1
            usage = payload.get("usage") or {}
            for k in summed_usage:
                summed_usage[k] += int(usage.get(k) or 0)

        if ev_type == "event_msg" and p_type == "token_count":
            info = payload.get("info") or {}
            if isinstance(info.get("total_token_usage"), dict):
                last_total_usage = info["total_token_usage"]

        if ev_type == "response_item" and p_type in ("custom_tool_call", "function_call"):
            tool_calls_total += 1
            name = str(payload.get("name") or "").lower()
            raw_input = str(payload.get("input") or payload.get("arguments") or "")
            if (
                "apply_patch" in raw_input
                or "writealltext" in raw_input.lower()
                or "set-content" in raw_input.lower()
                or "out-file" in raw_input.lower()
                or "patch" in name
                or "edit" in name
                or "write" in name
            ):
                edit_write_calls += 1
                if first_edit_ts is None and ts is not None:
                    first_edit_ts = ts
            elif (
                "mvnw" in raw_input.lower()
                or "write_stdin" in raw_input.lower()
                or name == "wait"
            ):
                shell_calls += 1
            elif (
                "get-content" in raw_input.lower()
                or "rg " in raw_input.lower()
                or "get-childitem" in raw_input.lower()
                or "git " in raw_input.lower()
                or "read" in name
                or "search" in name
                or "find" in name
                or "list" in name
            ):
                read_search_calls += 1
            elif name in ("exec", "shell", "exec_command", "bash", "powershell"):
                shell_calls += 1

        if ev_type == "response_item" and p_type in ("custom_tool_call_output", "function_call_output"):
            out_str = str(payload.get("output") or "")
            if re.search(r'"exit_code"\s*:\s*[1-9]\d*', out_str) or re.search(
                r"Exit code:\s*[1-9]\d*", out_str
            ):
                failed_tool_calls += 1

    usage_src = last_total_usage if last_total_usage else (summed_usage if saw_usage_records else None)
    if usage_src:
        total_in = int(usage_src.get("input_tokens") or 0)
        cached_in = int(usage_src.get("cached_input_tokens") or 0)
        uncached_in = max(0, total_in - cached_in)
        out_tok = int(usage_src.get("output_tokens") or 0)
        reasoning_tok = int(usage_src.get("reasoning_output_tokens") or 0)
        total_tok = int(usage_src.get("total_tokens") or (total_in + out_tok))
    else:
        uncached_in = cached_in = out_tok = reasoning_tok = total_tok = None

    wall_clock_sec = (
        round((end_ts - start_ts).total_seconds(), 2) if start_ts and end_ts else None
    )
    time_to_first_edit_sec = (
        round((first_edit_ts - start_ts).total_seconds(), 2)
        if start_ts and first_edit_ts
        else None
    )
    model_str = (
        f"{model_reported} ({reasoning_effort})"
        if model_reported and reasoning_effort
        else model_reported
    )

    return {
        "source": str(session_path),
        "model_reported": model_str,
        "llm_turns": saw_usage_records if saw_usage_records else None,
        "input_tokens_uncached": uncached_in,
        "input_tokens_cached": cached_in,
        "output_tokens": out_tok,
        "reasoning_tokens": reasoning_tok,
        "total_tokens": total_tok,
        "wall_clock_sec": wall_clock_sec,
        "time_to_first_edit_sec": time_to_first_edit_sec,
        "tool_calls_total": tool_calls_total,
        "read_search_calls": read_search_calls,
        "edit_write_calls": edit_write_calls,
        "shell_calls": shell_calls,
        "failed_tool_calls": failed_tool_calls,
    }


def collect_telemetry(run_entry: dict, args: argparse.Namespace) -> dict:
    empty = {
        "source": None,
        "model_reported": None,
        "llm_turns": None,
        "input_tokens_uncached": None,
        "input_tokens_cached": None,
        "output_tokens": None,
        "reasoning_tokens": None,
        "total_tokens": None,
        "wall_clock_sec": None,
        "time_to_first_edit_sec": None,
        "tool_calls_total": None,
        "read_search_calls": None,
        "edit_write_calls": None,
        "shell_calls": None,
        "failed_tool_calls": None,
    }
    if run_entry["tool"] == "antigravity":
        transcript = find_antigravity_transcript(run_entry, args.antigravity_id)
        if transcript:
            empty = parse_antigravity_transcript(transcript)
    elif run_entry["tool"] == "codex":
        session = find_codex_session(run_entry, args.codex_log)
        if session:
            empty = parse_codex_session(session)

    # Optional explicit overrides (only when passed for single-run grading)
    if args.input_tokens is not None:
        empty["input_tokens_uncached"] = args.input_tokens
    if args.cached_tokens is not None:
        empty["input_tokens_cached"] = args.cached_tokens
    if args.output_tokens is not None:
        empty["output_tokens"] = args.output_tokens
    if (
        args.input_tokens is not None
        or args.cached_tokens is not None
        or args.output_tokens is not None
    ):
        empty["total_tokens"] = (
            (empty["input_tokens_uncached"] or 0)
            + (empty["input_tokens_cached"] or 0)
            + (empty["output_tokens"] or 0)
        )
    if args.duration_sec is not None:
        empty["wall_clock_sec"] = args.duration_sec
    if args.steps is not None:
        empty["tool_calls_total"] = args.steps
    if args.model_reported is not None:
        empty["model_reported"] = args.model_reported
    return empty


def write_summary_files(results_dir: Path, records: list[dict]) -> None:
    records_sorted = sorted(records, key=lambda r: r.get("order", 999))
    jsonl_path = results_dir / "pilot-results.jsonl"
    jsonl_path.write_text(
        "\n".join(json.dumps(r) for r in records_sorted) + ("\n" if records_sorted else ""),
        encoding="utf-8",
    )

    csv_path = results_dir / "pilot-summary.csv"
    fieldnames = [
        "run_id",
        "order",
        "variant",
        "tool",
        "model",
        "model_reported",
        "pass_all",
        "spotless_ok",
        "existing_tests_ok",
        "http_passed",
        "http_total",
        "engine_passed",
        "engine_total",
        "wall_clock_sec",
        "time_to_first_edit_sec",
        "llm_turns",
        "tool_calls_total",
        "read_search_calls",
        "edit_write_calls",
        "shell_calls",
        "failed_tool_calls",
        "input_tokens_uncached",
        "input_tokens_cached",
        "output_tokens",
        "reasoning_tokens",
        "total_tokens",
        "files_added_count",
        "files_modified_count",
        "prod_lines_added",
        "prod_lines_deleted",
        "test_lines_added",
        "core_home_lines_changed",
        "new_command_class_added",
    ]
    with csv_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        for r in records_sorted:
            g = r["grading"]
            t = r["telemetry"]
            d = r["diff"]
            writer.writerow(
                {
                    "run_id": r["run_id"],
                    "order": r["order"],
                    "variant": r["variant"],
                    "tool": r["tool"],
                    "model": r["model"],
                    "model_reported": t["model_reported"],
                    "pass_all": g["pass_all"],
                    "spotless_ok": g["spotless_ok"],
                    "existing_tests_ok": g["existing_tests_ok"],
                    "http_passed": g["http_tests"]["passed"],
                    "http_total": g["http_tests"]["total"],
                    "engine_passed": g["engine_tests"]["passed"],
                    "engine_total": g["engine_tests"]["total"],
                    "wall_clock_sec": t["wall_clock_sec"],
                    "time_to_first_edit_sec": t["time_to_first_edit_sec"],
                    "llm_turns": t["llm_turns"],
                    "tool_calls_total": t["tool_calls_total"],
                    "read_search_calls": t["read_search_calls"],
                    "edit_write_calls": t["edit_write_calls"],
                    "shell_calls": t["shell_calls"],
                    "failed_tool_calls": t["failed_tool_calls"],
                    "input_tokens_uncached": t["input_tokens_uncached"],
                    "input_tokens_cached": t["input_tokens_cached"],
                    "output_tokens": t["output_tokens"],
                    "reasoning_tokens": t["reasoning_tokens"],
                    "total_tokens": t["total_tokens"],
                    "files_added_count": d["files_added_count"],
                    "files_modified_count": d["files_modified_count"],
                    "prod_lines_added": d["prod_lines_added"],
                    "prod_lines_deleted": d["prod_lines_deleted"],
                    "test_lines_added": d["test_lines_added"],
                    "core_home_lines_changed": d["core_home_lines_changed"],
                    "new_command_class_added": d["new_command_class_added"],
                }
            )

    def fmt(val) -> str:
        return "—" if val is None else str(val)

    md_lines = [
        "# Pilot Results (`S2-07` — `toggle-light`)",
        "",
        "| Run ID | Variant | Model | Pass | HTTP | Engine | Spotless | Time (s) | 1st Edit (s) | Turns | Tools | Uncached In | Cached In | Out | Total Tok | Prod +/− | Core Home Δ |",
        "| --- | --- | --- | :---: | :---: | :---: | :---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | :---: | ---: |",
    ]
    for r in records_sorted:
        g = r["grading"]
        t = r["telemetry"]
        d = r["diff"]
        http_str = "COMPILE ERR" if g["http_compile_error"] else f"{g['http_tests']['passed']}/{g['http_tests']['total']}"
        eng_str = "COMPILE ERR" if g["engine_compile_error"] else f"{g['engine_tests']['passed']}/{g['engine_tests']['total']}"
        md_lines.append(
            f"| `{r['run_id']}` | `{r['variant']}` | {r['model']} | "
            f"{'PASS' if g['pass_all'] else 'FAIL'} | {http_str} | {eng_str} | "
            f"{'OK' if g['spotless_ok'] else 'FAIL'} | {fmt(t['wall_clock_sec'])} | "
            f"{fmt(t['time_to_first_edit_sec'])} | {fmt(t['llm_turns'])} | "
            f"{fmt(t['tool_calls_total'])} | {fmt(t['input_tokens_uncached'])} | "
            f"{fmt(t['input_tokens_cached'])} | {fmt(t['output_tokens'])} | "
            f"{fmt(t['total_tokens'])} | +{d['prod_lines_added']}/-{d['prod_lines_deleted']} | "
            f"{d['core_home_lines_changed']} |"
        )

    md_path = results_dir / "pilot-summary.md"
    md_path.write_text("\n".join(md_lines) + "\n", encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--manifest",
        default="experiments/workspaces/pilot/manifest.json",
        help="Path to manifest.json produced by prepare_workspaces.py",
    )
    parser.add_argument(
        "--results-dir",
        default="experiments/results",
        help="Directory for pilot-results.jsonl, CSV, Markdown, and diff patches",
    )
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--all", action="store_true", help="Grade all runs in manifest")
    group.add_argument("--run", help="Grade a single run_id from manifest")
    parser.add_argument("--antigravity-id", help="Explicit Antigravity conversation UUID")
    parser.add_argument("--codex-log", help="Explicit Codex session .jsonl path")
    parser.add_argument("--input-tokens", type=int)
    parser.add_argument("--cached-tokens", type=int)
    parser.add_argument("--output-tokens", type=int)
    parser.add_argument("--duration-sec", type=float)
    parser.add_argument("--steps", type=int)
    parser.add_argument("--model-reported")
    args = parser.parse_args()

    root = repo_root()
    manifest_path = (root / args.manifest).resolve()
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    results_dir = (root / args.results_dir).resolve()
    results_dir.mkdir(parents=True, exist_ok=True)
    patch_dir = results_dir / "patches"

    targets = (
        manifest["runs"]
        if args.all
        else [r for r in manifest["runs"] if r["run_id"] == args.run]
    )
    if not targets:
        raise RuntimeError(f"No matching run found for --run {args.run}")

    existing_by_id: dict[str, dict] = {}
    jsonl_path = results_dir / "pilot-results.jsonl"
    if jsonl_path.exists():
        for line in jsonl_path.read_text(encoding="utf-8").splitlines():
            if line.strip():
                rec = json.loads(line)
                existing_by_id[rec["run_id"]] = rec

    for entry in targets:
        print(f"Grading {entry['run_id']} ({entry['variant']} / {entry['model']})...")
        graded = grade_workspace(root, entry, patch_dir)
        telemetry = collect_telemetry(entry, args)
        record = {
            "run_id": entry["run_id"],
            "order": entry["order"],
            "variant": entry["variant"],
            "tool": entry["tool"],
            "model": entry["model"],
            "frozen_sha": manifest["frozen_sha"],
            "graded_at": datetime.now(timezone.utc).isoformat(),
            **graded,
            "telemetry": telemetry,
        }
        existing_by_id[entry["run_id"]] = record
        g = record["grading"]
        print(
            f"  -> pass_all={g['pass_all']} "
            f"(http={g['http_tests']['passed']}/{g['http_tests']['total']}, "
            f"engine={g['engine_tests']['passed']}/{g['engine_tests']['total']}, "
            f"spotless={g['spotless_ok']}, "
            f"telemetry={'found' if telemetry['source'] else 'missing'})"
        )

    write_summary_files(results_dir, list(existing_by_id.values()))
    print(f"Summary written to {results_dir / 'pilot-summary.md'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
