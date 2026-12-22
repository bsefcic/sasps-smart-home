"""Run with python3 -B verify_final.py. No external dependencies or model calls."""
import csv
import json
from pathlib import Path

root = Path(__file__).resolve().parent
def records(name):
    return [json.loads(line) for line in (root / name).read_text().splitlines()]

runs = records("final-runs.jsonl")
audit = records("final-audit.jsonl")
with (root / "final-summary.csv").open() as f:
    summary = list(csv.DictReader(f))

fields = ["id", "variant", "calls", "input", "output", "cached", "firstCached"]
for tool, file_key, total in [
    ("Codex", "codex", 57),
    ("Claude Code", "claude", 95),
    ("Antigravity Gemini", "antigravity", 82),
]:
    with (root / f"final-{file_key}-calls.csv").open() as f:
        reader = csv.DictReader(f)
        assert reader.fieldnames == fields
        sessions = list(reader)
    assert len(sessions) == 6
    assert sessions == [
        {key: row[key] for key in fields} for row in summary if row["tool"] == tool
    ]
    assert sum(int(row["calls"]) for row in sessions) == total

assert [r["id"] for r in runs] == [f"R{i:02}" for i in range(1,19)]
assert "".join(r["variant"] for r in runs) == "ABABABBABABAABABAB"
assert {r["sha"] for r in runs} == {"5b36245ea58d4bde10beec472d5df9e97956636a"}
assert {r["evaluator"] for r in runs} == {"3c785a312170987258e69f82c91775fa9d7fb707db720daddf8a1228aef0db60"}
for r, a, row in zip(runs, audit, summary, strict=True):
    assert r["id"] == a["id"] == row["id"]
    assert row["variant"] == {"A": "Baseline", "B": "Patterns"}[r["variant"]]
    assert row["tool"] == r["tool"] and row["effortRequested"] == "medium"
    reported = a.get("reportedEffort") or a.get("observed", {}).get("effort")
    assert row["effortReported"] == (reported or "")
    s, = r["samples"]
    assert s["seconds"] == r["seconds"] <= 1800
    assert round(r["seconds"], 3) == float(row["seconds"])
    assert all(int(row[k]) == v for k,v in (s["diff"] | r["usage"]).items())
    tests = s.get("tests", {})
    ok = (not s["invalid"] and len(tests) == 6 and all(tests.values())
          and s.get("verify") == s.get("originalVerify") == s.get("exitCode") == 0)
    assert r["status"] == "submitted" and ok == r["success"] == (row["verdict"]=="PASS")
    assert len(tests) == int(row["testsReported"]) == int(row["testsPassed"]) == 6
    if r["tool"] == "Claude Code":
        assert a["initModel"] == a["assistantModel"] == row["model"] == "claude-opus-5-5"
        assert a["modelsInResult"] == [row["model"]]
        assert a["reportedEffort"] is None and a["requestedEffort"] == "medium"
        c = a["calls"]
        assert [x["call"] for x in c] == list(range(1, len(c) + 1))
        assert all(isinstance(x["output_tokens"], int) and x["output_tokens"] >= 0 for x in c)
        assert a["raw"]["cache_read_input_tokens"] == r["usage"]["cached"]
        assert len(c) == r["usage"]["calls"]
        assert int(c[0]["cache_read_input_tokens"]) == a["firstCacheRead"] == int(row["firstCached"])
        for k in ("input_tokens","cache_read_input_tokens","cache_creation_input_tokens"):
            assert sum(int(x[k]) for x in c) == a["raw"][k]
        assert a["raw"]["output_tokens"] == a["modelCounters"]["outputTokens"] == r["usage"]["output"]
        assert sum(a["raw"][k] for k in ("input_tokens","cache_read_input_tokens","cache_creation_input_tokens")) == r["usage"]["input"]
    else:
        o = a["observed"]
        assert o["model"] == row["model"] and o["firstCached"] == int(row["firstCached"])
        if r["tool"] == "Codex":
            assert o["firstInput"] >= o["firstCached"] >= 0
            assert o["effort"] == "medium" and o["isolationProbe"] and o["neutralPrompt"]
        else:
            assert o["bypassCompleted"] == 0 and o["blockedProbes"] > 0
            assert len(o["generations"]) == r["usage"]["calls"]
            for k, field in (("input","input_tokens"),("cached","cache_read_tokens"),("output","output_tokens")):
                assert sum(g[field] for g in o["generations"]) == r["usage"][k]
            first = o["generations"][0]
            assert first["input_tokens"] == o["firstInput"]
            assert first["cache_read_tokens"] == o["firstCached"]
assert sum(r["usage"]["calls"] for r in runs) == 234
print(sum(r["success"] for r in runs), "PASS /", len(runs))
