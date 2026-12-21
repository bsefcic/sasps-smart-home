import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import run


class RunnerTest(unittest.TestCase):
    def test_reference(self):
        run.compare_sources(run.PR, run.resolve("HEAD"))
        with self.assertRaises(SystemExit):
            run.compare_sources(run.PR, run.resolve(run.PR + "^"))

    def test_fetch_main_uses_origin(self):
        with patch("run.subprocess.run") as fetch, patch("run.resolve") as resolve:
            self.assertEqual(run.fetch_main(), resolve.return_value)
            fetch.assert_called_once_with(
                ["git", "fetch", "origin", "refs/heads/main:refs/remotes/origin/main"],
                cwd=run.ROOT,
                check=True,
            )
            resolve.assert_called_once_with("origin/main")
            resolve.reset_mock()
            fetch.side_effect = run.subprocess.CalledProcessError(1, ["git", "fetch"])
            with self.assertRaises(run.subprocess.CalledProcessError):
                run.fetch_main()
            resolve.assert_not_called()

    def test_model_lock(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            run.write(
                out / "lock.json",
                dict(
                    protocol=run.protocol_hash(), preview=False, models=None, sha=run.PR
                ),
            )
            with self.assertRaises(SystemExit):
                run.operate(out, "start", "R01", "submitted")
            run.write(out / "models.json", dict.fromkeys(run.TOOLS))
            with self.assertRaises(SystemExit):
                run.lock_models(out)
            (out / "models.json").write_text(
                run.json.dumps(dict.fromkeys(run.TOOLS, "test-only"))
            )
            run.lock_models(out)
            with self.assertRaises(FileExistsError):
                run.lock_models(out)
            (out / "models.json").write_text("{}")
            with self.assertRaises(SystemExit):
                run.operate(out, "start", "R01", "submitted")

    def test_additive_regression_tests(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            a, b = out / "A.java", out / "B.java"
            initial = "class X {\n  @Test void check() { assertTrue(true); }\n}\n"
            a.write_text(initial)
            extra = "  @Test void regression() { assertTrue(true); }\n"
            updated = "import java.util.List;\n" + initial.replace(
                "class X {\n", "class X {\n" + extra
            )
            b.write_text(updated)
            self.assertTrue(run.additive_tests(a, b))
            for bad in [
                updated.replace("check() { assertTrue(true);", "check() {"),
                updated.replace("@Test void check", "@Disabled @Test void check"),
                updated.replace("class X", "@Disabled class X"),
                updated.replace("assertTrue(true); }\n}", "assertTrue(false); }\n}"),
                updated.replace("@Test void regression", "@BeforeEach void regression"),
            ]:
                b.write_text(bad)
                self.assertFalse(run.additive_tests(a, b))

    def test_nested_additions(self):
        with tempfile.TemporaryDirectory() as tmp:
            a, b = Path(tmp) / "A.java", Path(tmp) / "B.java"
            initial = """class X {
  @Test void check() {}
  @org.junit.jupiter.api.Nested class Inner {
    @Nested class Group {
      @Test void original() {}
    }
  }
}
"""
            a.write_text(initial)
            changed = initial.replace(
                "      @Test void original", "      @Test void check() {}\n      @Test void original"
            )
            b.write_text(changed)
            self.assertTrue(run.additive_tests(a, b))
            for bad in [
                changed.replace("original() {}", "original() { fail(); }"),
                changed.replace("      @Test void check", "      @Disabled @Test void check"),
                changed.replace("      @Test void check", "      void helper"),
                changed.replace("@Nested class Group", "@Nested class Other"),
            ]:
                b.write_text(bad)
                self.assertFalse(run.additive_tests(a, b))

    def test_openapi_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            before, after = out / "before", out / "after"
            before.mkdir()
            api = after / "server/src/main/resources/static/openapi.yaml"
            api.parent.mkdir(parents=True)
            api.write_text("openapi")
            self.assertEqual([], run.diff(before, after, out)[1])
            api.rename(api.with_name("other.yaml"))
            self.assertEqual(1, len(run.diff(before, after, out)[1]))

    def test_amendment(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            lock = dict(protocol="old", sha=run.PR)
            with self.assertRaises(SystemExit):
                run.evaluator_hash(out, lock)
            run.write(
                out / "evaluator-v2.json",
                dict(original="old", updated=run.protocol_hash(), sha=run.PR),
            )
            self.assertEqual(run.evaluator_hash(out, lock), run.protocol_hash())
            with patch("run.protocol_hash", return_value="other"), self.assertRaises(
                SystemExit
            ):
                run.evaluator_hash(out, lock)

    def test_schedule(self):
        rows = run.schedule()
        self.assertEqual(len(set(r["id"] for r in rows)), 18)
        for tool in run.TOOLS:
            series = "".join(r["variant"] for r in rows if r["tool"] == tool)
            self.assertIn(series, ["AB" * 3, "BA" * 3])

    def test_changes(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            a, b = out / "before", out / "after"
            for d in (a, b):
                (d / "src/main/java").mkdir(parents=True)
            (a / "src/main/java/X.java").write_text("one\n")
            (b / "src/main/java/X.java").write_text("two\n")
            (b / "src/main/java/Y.java").write_text("three\n")
            counts, invalid = run.diff(a, b, out)
            self.assertEqual([], invalid)
            self.assertEqual(
                dict(
                    filesModified=1,
                    filesAdded=1,
                    filesDeleted=0,
                    linesAdded=2,
                    linesDeleted=1,
                ),
                counts,
            )
            (b / "pom.xml").write_text("invalid")
            self.assertEqual(["pom.xml"], run.diff(a, b, out)[1])

    def test_timeout_and_no_retry(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            for d in (out / "A", out / "R01/project"):
                d.mkdir(parents=True)
                (d / "pom.xml").write_text("original")
            run.write(
                out / "lock.json",
                dict(
                    protocol=run.protocol_hash(),
                    runs=run.schedule(),
                    hashes={"A": run.digest(out / "A")},
                    models={"Codex": None},
                    preview=True,
                    sha=run.PR,
                ),
            )
            run.write(out / "R01/usage.json", dict.fromkeys(run.FIELDS))
            with patch("run.time.time", return_value=1):
                run.operate(out, "start", "R01", "submitted")
                with self.assertRaises(FileExistsError):
                    run.operate(out, "start", "R01", "submitted")
            (out / "R01/project/pom.xml").write_text("changed")
            with patch("run.time.time", return_value=1802):
                run.operate(out, "stop", "R01", "submitted")
            run.operate(out, "grade", "R01", "submitted")
            record = run.load(out / "R01/result.json")
            self.assertEqual("timeout", record["status"])
            self.assertFalse(record["success"])
            with self.assertRaises(SystemExit):
                run.operate(out, "start", "R01", "submitted")


if __name__ == "__main__":
    unittest.main()
