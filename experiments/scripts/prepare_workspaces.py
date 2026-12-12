#!/usr/bin/env python3
"""Generate isolated, neutral A/B workspaces for the S2-07 AI pilot."""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import io
import json
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import sys
import tarfile

DEFAULT_FROZEN_SHA = "e088b4affadfc2b7f4ea87e6b28927f264282615"

PILOT_RUNS = [
    {
        "run_id": "01-carbon-baseline",
        "order": 1,
        "variant": "baseline",
        "tool": "antigravity",
        "model": "Google Carbon",
    },
    {
        "run_id": "02-carbon-patterns",
        "order": 2,
        "variant": "patterns",
        "tool": "antigravity",
        "model": "Google Carbon",
    },
    {
        "run_id": "03-opus-patterns",
        "order": 3,
        "variant": "patterns",
        "tool": "antigravity",
        "model": "Claude Opus",
    },
    {
        "run_id": "04-opus-baseline",
        "order": 4,
        "variant": "baseline",
        "tool": "antigravity",
        "model": "Claude Opus",
    },
    {
        "run_id": "05-gpt62sol-baseline",
        "order": 5,
        "variant": "baseline",
        "tool": "codex",
        "model": "GPT 6.2 Sol",
    },
    {
        "run_id": "06-gpt62sol-patterns",
        "order": 6,
        "variant": "patterns",
        "tool": "codex",
        "model": "GPT 6.2 Sol",
    },
]


def repo_root() -> Path:
    return Path(__file__).resolve().parents[2]


def handle_remove_readonly(func, path, exc_info) -> None:
    os.chmod(path, stat.S_IWRITE)
    func(path)


def rmtree_force(path: Path) -> None:
    if path.exists():
        shutil.rmtree(path, onerror=handle_remove_readonly)


def run_cmd(cmd: list[str], cwd: Path, check: bool = True) -> subprocess.CompletedProcess[str]:
    if os.name == "nt" and cmd[0].endswith(".cmd"):
        cmd = ["cmd", "/c", *cmd]
    return subprocess.run(
        cmd,
        cwd=str(cwd),
        text=True,
        capture_output=True,
        encoding="utf-8",
        errors="replace",
        check=check,
    )


def extract_git_archive(root: Path, ref: str, dest: Path) -> None:
    proc = subprocess.run(
        ["git", "archive", "--format=tar", ref],
        cwd=str(root),
        capture_output=True,
        check=True,
    )
    dest.mkdir(parents=True, exist_ok=True)
    with tarfile.open(fileobj=io.BytesIO(proc.stdout), mode="r:") as tf:
        tf.extractall(path=dest, filter="data")


def remove_xml_dependency(pom_text: str, artifact_id: str) -> str:
    pattern = re.compile(
        r"\s*<dependency>\s*<groupId>ro\.upb\.sasps</groupId>\s*"
        rf"<artifactId>{re.escape(artifact_id)}</artifactId>\s*"
        r"<version>\$\{project\.version\}</version>\s*</dependency>",
        re.MULTILINE,
    )
    updated, count = pattern.subn("", pom_text)
    if count != 1:
        raise RuntimeError(f"Expected 1 dependency match for {artifact_id}, got {count}")
    return updated


def patch_root_pom(ws: Path, other_variant: str) -> None:
    pom = ws / "pom.xml"
    text = pom.read_text(encoding="utf-8")
    for mod in (f"implementations/{other_variant}", "app", "benchmarks"):
        pattern = re.compile(rf"\s*<module>{re.escape(mod)}</module>\s*", re.MULTILINE)
        text, count = pattern.subn("\n", text)
        if count != 1:
            raise RuntimeError(f"Expected 1 module entry for {mod}, got {count}")
    pom.write_text(text, encoding="utf-8")


def patch_server(ws: Path, variant: str, other_variant: str) -> None:
    # 1. server/pom.xml
    server_pom = ws / "server" / "pom.xml"
    server_pom.write_text(
        remove_xml_dependency(
            server_pom.read_text(encoding="utf-8"), f"smart-home-{other_variant}"
        ),
        encoding="utf-8",
    )

    # 2. application.properties
    props = ws / "server" / "src" / "main" / "resources" / "application.properties"
    props_text = props.read_text(encoding="utf-8")
    props_text = re.sub(
        r"^smart-home\.variant=.*$",
        f"smart-home.variant={variant}",
        props_text,
        flags=re.MULTILINE,
    )
    props.write_text(props_text, encoding="utf-8")

    # 3. openapi.yaml (neutralize variant comments)
    openapi = ws / "server" / "src" / "main" / "resources" / "static" / "openapi.yaml"
    openapi_text = openapi.read_text(encoding="utf-8")
    openapi_text = openapi_text.replace(
        "Baseline and patterns expose the same HTTP contract. ", ""
    )
    openapi_text = re.sub(
        r"servers:\r?\n\s*- url: http://127\.0\.0\.1:8080\r?\n\s*description:.*\r?\n"
        r"\s*- url: http://127\.0\.0\.1:8081\r?\n\s*description:.*\r?\n",
        "servers:\n  - url: http://127.0.0.1:8080\n    description: local server\n",
        openapi_text,
    )
    openapi.write_text(openapi_text, encoding="utf-8")

    # 4. HomeConfiguration.java
    home_cls = "BaselineHome" if variant == "baseline" else "PatternsHome"
    home_cfg = (
        ws
        / "server"
        / "src"
        / "main"
        / "java"
        / "ro"
        / "upb"
        / "sasps"
        / "smarthome"
        / "server"
        / "HomeConfiguration.java"
    )
    cfg_text = f"""package ro.upb.sasps.smarthome.server;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import ro.upb.sasps.smarthome.{variant}.{home_cls};
import ro.upb.sasps.smarthome.contracts.SmartHome;

@Configuration(proxyBeanMethods = false)
public class HomeConfiguration {{
  @Bean
  SmartHome smartHome(@Value("${{smart-home.variant}}") String variant) {{
    if (!"{variant}".equals(variant)) {{
      throw new IllegalArgumentException("Unsupported smart-home.variant: " + variant);
    }}
    return new {home_cls}();
  }}

  @Bean
  WebMvcConfigurer cors(@Value("${{smart-home.cors.allowed-origins}}") String origins) {{
    String[] allowed = Arrays.stream(origins.split(",")).map(String::trim).toArray(String[]::new);
    return new WebMvcConfigurer() {{
      @Override
      public void addCorsMappings(CorsRegistry registry) {{
        registry
            .addMapping("/api/**")
            .allowedOrigins(allowed)
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
            .allowedHeaders("Content-Type", HouseholdController.MEMBER_HEADER);
      }}
    }};
  }}
}}
"""
    home_cfg.write_text(cfg_text, encoding="utf-8")

    # 5. Remove the other variant's server HTTP test classes
    other_cap = "Patterns" if other_variant == "patterns" else "Baseline"
    test_dir = ws / "server" / "src" / "test" / "java" / "ro" / "upb" / "sasps" / "smarthome" / "server"
    for name in (f"{other_cap}HttpTest.java", f"{other_cap}HouseholdHttpTest.java"):
        target = test_dir / name
        if target.exists():
            target.unlink()


def patch_acceptance_tests(ws: Path, variant: str, other_variant: str) -> None:
    acc_pom = ws / "acceptance-tests" / "pom.xml"
    acc_pom.write_text(
        remove_xml_dependency(
            acc_pom.read_text(encoding="utf-8"), f"smart-home-{other_variant}"
        ),
        encoding="utf-8",
    )

    acc_dir = (
        ws
        / "acceptance-tests"
        / "src"
        / "test"
        / "java"
        / "ro"
        / "upb"
        / "sasps"
        / "smarthome"
        / "acceptance"
    )
    arch_test = acc_dir / "ArchitectureBoundaryTest.java"
    if arch_test.exists():
        arch_test.unlink()

    home_cls = "BaselineHome" if variant == "baseline" else "PatternsHome"
    other_cls = "PatternsHome" if other_variant == "patterns" else "BaselineHome"

    # HomeAcceptanceTest.java
    home_acc = acc_dir / "HomeAcceptanceTest.java"
    hat_text = home_acc.read_text(encoding="utf-8")
    hat_text = hat_text.replace(
        f"import ro.upb.sasps.smarthome.{other_variant}.{other_cls};\n", ""
    )
    hat_text = re.sub(
        r"static Stream<Arguments> implementations\(\)\s*\{\s*return Stream\.of\([\s\S]*?\);\s*\}",
        f"""static Stream<Arguments> implementations() {{
    return Stream.of(
        Arguments.of("{variant}", (Supplier<SmartHome>) {home_cls}::new));
  }}""",
        hat_text,
        count=1,
    )
    home_acc.write_text(hat_text, encoding="utf-8")

    # HouseholdAcceptanceTest.java
    hh_acc = acc_dir / "HouseholdAcceptanceTest.java"
    if hh_acc.exists():
        hh_text = hh_acc.read_text(encoding="utf-8")
        hh_text = re.sub(
            r"List\.of\(\s*new ro\.upb\.sasps\.smarthome\.baseline\.BaselineHome\(\),\s*"
            r"new ro\.upb\.sasps\.smarthome\.patterns\.PatternsHome\(\)\)",
            f"List.of(new ro.upb.sasps.smarthome.{variant}.{home_cls}())",
            hh_text,
            count=1,
        )
        hh_acc.write_text(hh_text, encoding="utf-8")


def assert_isolated(ws: Path, variant: str, other_variant: str) -> None:
    forbidden_paths = [
        ws / "implementations" / other_variant,
        ws / "docs",
        ws / "experiments",
        ws / "benchmarks",
        ws / "app",
        ws / ".agent",
        ws / ".github",
        ws / "README.md",
        ws / "CONTRIBUTING.md",
        ws / "acceptance-tests"
        / "src"
        / "test"
        / "java"
        / "ro"
        / "upb"
        / "sasps"
        / "smarthome"
        / "acceptance"
        / "ArchitectureBoundaryTest.java",
    ]
    for p in forbidden_paths:
        if p.exists():
            raise RuntimeError(f"Isolation leak: forbidden path still exists: {p}")

    # Verify neutral AGENTS.md has no architecture hints
    agents_text = (ws / "AGENTS.md").read_text(encoding="utf-8").lower()
    for banned in ("baseline", "patterns", "command", "adapter", "strategy", "composite", "observer"):
        if banned in agents_text:
            raise RuntimeError(f"Isolation leak: '{banned}' found in neutral AGENTS.md")


def prepare_one(
    root: Path,
    ref: str,
    ws: Path,
    variant: str,
    neutral_agents: str,
    force: bool,
) -> None:
    if ws.exists():
        if not force:
            raise RuntimeError(f"Workspace already exists (use --force to overwrite): {ws}")
        rmtree_force(ws)

    other_variant = "patterns" if variant == "baseline" else "baseline"
    extract_git_archive(root, ref, ws)

    for rel in (
        f"implementations/{other_variant}",
        "app",
        "benchmarks",
        "experiments",
        "docs",
        ".agent",
        ".github",
        "README.md",
        "CONTRIBUTING.md",
        "AGENTS.md",
        "CLAUDE.md",
        f"implementations/{variant}/AGENTS.md",
    ):
        target = ws / rel
        if target.is_dir():
            rmtree_force(target)
        elif target.exists():
            target.unlink()

    (ws / "AGENTS.md").write_text(neutral_agents, encoding="utf-8")
    (ws / "CLAUDE.md").write_text(neutral_agents, encoding="utf-8")

    patch_root_pom(ws, other_variant)
    patch_server(ws, variant, other_variant)
    patch_acceptance_tests(ws, variant, other_variant)
    assert_isolated(ws, variant, other_variant)

    # Ensure Spotless formatting is clean before committing initial baseline
    mvnw = str(ws / ("mvnw.cmd" if os.name == "nt" else "mvnw"))
    spotless_res = run_cmd([mvnw, "spotless:apply"], cwd=ws, check=False)
    if spotless_res.returncode != 0:
        raise RuntimeError(
            f"spotless:apply failed in {ws}:\n{spotless_res.stdout}\n{spotless_res.stderr}"
        )

    # Remove target directories created by spotless if any, keeping clean initial repo
    for target_dir in ws.rglob("target"):
        if target_dir.is_dir():
            rmtree_force(target_dir)

    run_cmd(["git", "init"], cwd=ws)
    run_cmd(["git", "config", "user.name", "Pilot Base"], cwd=ws)
    run_cmd(["git", "config", "user.email", "pilot@local.invalid"], cwd=ws)
    run_cmd(["git", "add", "-A"], cwd=ws)
    run_cmd(["git", "commit", "-m", "Initial workspace"], cwd=ws)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ref", default=DEFAULT_FROZEN_SHA, help="Frozen git ref/SHA to archive")
    parser.add_argument(
        "--out",
        default="experiments/workspaces/pilot",
        help="Output parent directory for generated workspaces",
    )
    parser.add_argument(
        "--runs",
        nargs="*",
        help="Optional subset of run IDs to generate (default: all 6)",
    )
    parser.add_argument("--force", action="store_true", help="Overwrite existing workspaces")
    parser.add_argument(
        "--verify",
        action="store_true",
        help="Run mvnw clean verify on one baseline and one patterns workspace",
    )
    args = parser.parse_args()

    root = repo_root()
    out_dir = (root / args.out).resolve()
    neutral_agents = (root / "experiments" / "pilot" / "NEUTRAL_AGENTS.md").read_text(
        encoding="utf-8"
    )
    resolved_sha = run_cmd(["git", "rev-parse", args.ref], cwd=root).stdout.strip()

    selected = [
        r for r in PILOT_RUNS if not args.runs or r["run_id"] in set(args.runs)
    ]
    if not selected:
        raise RuntimeError("No matching runs selected")

    out_dir.mkdir(parents=True, exist_ok=True)
    verified_variants: set[str] = set()

    for entry in selected:
        ws = out_dir / entry["run_id"]
        print(f"[{entry['order']}] Preparing {entry['run_id']} ({entry['variant']}) -> {ws}")
        prepare_one(root, resolved_sha, ws, entry["variant"], neutral_agents, args.force)

        if args.verify and entry["variant"] not in verified_variants:
            print(f"    Verifying {entry['run_id']} with mvnw clean verify...")
            mvnw = str(ws / ("mvnw.cmd" if os.name == "nt" else "mvnw"))
            res = run_cmd([mvnw, "clean", "verify"], cwd=ws, check=False)
            if res.returncode != 0:
                print(res.stdout)
                print(res.stderr, file=sys.stderr)
                raise RuntimeError(f"Verification failed for {entry['run_id']}")
            # Clean target so the workspace starts fresh without build artifacts
            for target_dir in ws.rglob("target"):
                if target_dir.is_dir():
                    rmtree_force(target_dir)
            verified_variants.add(entry["variant"])
            print(f"    Verified OK ({entry['variant']}).")

    manifest = {
        "frozen_sha": resolved_sha,
        "created_at": datetime.now(timezone.utc).isoformat(),
        "runs": [
            {
                **entry,
                "workspace": str((out_dir / entry["run_id"]).resolve()),
            }
            for entry in PILOT_RUNS
        ],
    }
    manifest_path = out_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(f"Manifest written to {manifest_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
