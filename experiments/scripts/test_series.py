import concurrent.futures
import json
from pathlib import Path
import tempfile
import threading
import unittest
from unittest.mock import patch
import series as s


class ParallelTest(unittest.TestCase):
    def test_usage(self):
        for app, event, want in [
            (
                "codex",
                dict(
                    type="turn.completed",
                    usage=dict(
                        input_tokens=20, cached_input_tokens=13, output_tokens=3
                    ),
                ),
                [20, 13],
            ),
            (
                "claude",
                dict(
                    type="result",
                    subtype="success",
                    usage=dict(
                        input_tokens=2,
                        cache_read_input_tokens=13,
                        cache_creation_input_tokens=5,
                        output_tokens=3,
                    ),
                ),
                [20, 13],
            ),
            (
                "antigravity",
                dict(
                    event="result",
                    result=dict(
                        status="SUCCESS",
                        usage=dict(
                            input_tokens=20, cache_read_tokens=13, output_tokens=3
                        ),
                    ),
                ),
                [20, 13],
            ),
        ]:
            ok, data, _ = s.read_usage(app, [b"noise", json.dumps(event)])
            self.assertTrue(ok)
            self.assertEqual([data["input"], data["cached"]], want)
            self.assertEqual(data["output"], 3)
            self.assertIsNone(data["calls"])
            self.assertFalse(s.read_usage(app, [])[0])
        event = json.dumps(dict(type="assistant", message=dict(id="same")))
        self.assertEqual(s.read_usage("claude", [event, event])[1]["calls"], 1)

    def test_windows_series(self):
        with patch.object(s.sys, "platform", "win32"):
            with self.assertRaisesRegex(SystemExit, "macOS"):
                s.series("codex", "check")

    @unittest.skipIf(s.sys.platform == "win32", "Uses POSIX process groups")
    def test_timeout(self):
        with tempfile.TemporaryDirectory() as tmp, tempfile.TemporaryFile() as f:
            self.assertIsNone(s.invoke(["/bin/sleep", "4"], Path(tmp), f, f, 0.07))

    @unittest.skipIf(s.sys.platform == "win32", "Uses POSIX file locks and symlinks")
    def test_series(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            root = base / "final"
            root.mkdir()
            rows = s.run.schedule()
            hashes = {}
            for key in "AB":
                (root / key).mkdir()
                (root / key / "key").write_text(key)
                hashes[key] = s.run.digest(root / key)
            for row in rows:
                d = root / row["id"]
                d.mkdir()
                s.shutil.copytree(root / row["variant"], d / "project")
                s.run.write(d / "usage.json", dict.fromkeys(s.run.FIELDS))
                if row["id"] <= "R04":
                    s.run.write(d / "result.json", dict(keep=True))
            models = {x[0]: x[3] for x in s.APPS.values()}
            s.run.write(root / "models.json", models)
            s.run.write(root / "models.lock.json", dict(sha="test", models=models))
            s.run.write(
                root / "lock.json",
                dict(
                    protocol=s.run.protocol_hash(),
                    sha="test",
                    hashes=hashes,
                    runs=rows,
                    budgetSeconds=s.run.LIMIT,
                ),
            )
            barrier = threading.Barrier(3)
            seen = {app: [] for app in s.APPS}

            def fake(cmd, work, out, err, limit):
                app = cmd[0]
                seen[app].append((work / "key").read_text())
                if len(seen[app]) == 1:
                    barrier.wait(5)
                (work / "new.java").write_text("new")
                event = {
                    "claude": dict(type="result", subtype="success"),
                    "codex": dict(type="turn.completed"),
                    "antigravity": dict(event="result", result=dict(status="SUCCESS")),
                }[app]
                out.write(json.dumps(event).encode())
                return 0

            def grade(d):
                self.assertEqual(s.run.load(d / "stop.json")["status"], "submitted")
                self.assertTrue(next(d.glob("sample-*/source/new.java")).exists())
                s.run.write(d / "result.json", {"success": True})

            with patch.object(s, "ROOT", root), patch.object(
                s.run, "BASE", base
            ), patch.object(s, "check", lambda a: a), patch.object(
                s, "invoke", fake
            ), patch.object(
                s, "grade", grade
            ):
                with concurrent.futures.ThreadPoolExecutor(3) as pool:
                    for f in [pool.submit(s.series, a, a) for a in s.APPS]:
                        f.result()
                for app in s.APPS:
                    s.series(app, app)
                self.assertEqual(
                    seen,
                    dict(
                        codex=list("AB"),
                        claude=list("BABABA"),
                        antigravity=list("ABABAB"),
                    ),
                )
                self.assertEqual(len(list((base / "series").glob("*/*/R*"))), 18)
                self.assertEqual(s.run.load(root / "R04/result.json"), {"keep": True})
                self.assertFalse((root / "R04/start.json").exists())


if __name__ == "__main__":
    unittest.main()
