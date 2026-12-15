#!/usr/bin/env python3
"""Capstone scorecard: runs the verifier and prints your row for the board.

What it does, in order:
  1. Checks the rules: the acceptance test file is unchanged, no test was deleted, none is disabled.
  2. Runs every test, the acceptance tests included:  mvn -B -Pcapstone test
  3. Reads your harness's turns and tokens from its log (the --stats JSON line), or from --tokens/--turns.
  4. Prints one line to paste in the class chat, and writes capstone-scorecard.json.

Ranking: qualified first (every test green, 6/6 acceptance, rules kept), then fewest tokens
(input + output), then fewest turns.

Examples:
  python3 scripts/capstone_score.py --name asha --stats run.log
  python3 scripts/capstone_score.py --name asha --tokens 182000 --turns 31
  python3 scripts/capstone_score.py --name asha --stats run.log --offline     # Maven cache already warm
  python3 scripts/capstone_score.py --name asha --stats run.log --no-run      # reuse the last test reports

Only the Python standard library is used.
"""
import argparse
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ACCEPTANCE = "e2e-tests/src/test/java/com/demo/ecommerce/e2e/capstone/CouponCheckoutAcceptanceTest.java"
ACCEPTANCE_CLASS = "CouponCheckoutAcceptanceTest"
ACCEPTANCE_SHA256 = "fe7d92748d30b2e034cc0adf0474d81146760c0096f319f8f0ac190f2084eed8"   # sha256 of the file above, with \n line endings
ACCEPTANCE_TESTS = 6
BASELINE_TEST_METHODS = 11                        # 5 existing tests + 6 acceptance tests


# Every test file that ships with the repo must stay exactly as it is.
# You may add new test files, but not change or delete these.
BASELINE_TEST_FILES = {
    "e2e-tests/src/test/java/com/demo/ecommerce/e2e/EcommerceMicroservicesE2ETest.java": "7bfcef9fc91cca57de635722a2275f4f2d54f2e75ea3e5b32825ab1d4fa39b30",
    "e2e-tests/src/test/java/com/demo/ecommerce/e2e/capstone/CouponCheckoutAcceptanceTest.java": "fe7d92748d30b2e034cc0adf0474d81146760c0096f319f8f0ac190f2084eed8",
    "inventory-service/src/test/java/com/demo/ecommerce/inventory/InMemoryInventoryRepositoryTest.java": "4639a4f56d30a0b361a346cd685d259d7541d8ad32bdc59e63f8b22a4f77af0d",
    "product-service/src/test/java/com/demo/ecommerce/product/ProductControllerTest.java": "9e84f344dd1bb016903ef9285f311c4367698ded80431125fc8960fdaa210be4",
}


def sha256_normalized(path):
    data = open(path, "rb").read().replace(b"\r\n", b"\n")
    return hashlib.sha256(data).hexdigest()


def test_sources():
    return glob.glob(os.path.join(ROOT, "**", "src", "test", "java", "**", "*.java"), recursive=True)


def check_rules():
    """Returns a list of broken rules. Empty means the rules were kept."""
    problems = []
    path = os.path.join(ROOT, ACCEPTANCE)
    if not os.path.exists(path):
        problems.append(f"{ACCEPTANCE} is missing")
    elif sha256_normalized(path) != ACCEPTANCE_SHA256:
        problems.append(f"{ACCEPTANCE} was changed (put it back: git checkout -- {ACCEPTANCE})")
    for rel, digest in BASELINE_TEST_FILES.items():
        full = os.path.join(ROOT, rel)
        if not os.path.exists(full):
            problems.append(f"{rel} was deleted (put it back: git checkout -- {rel})")
        elif rel != ACCEPTANCE and sha256_normalized(full) != digest:
            problems.append(f"{rel} was changed (put it back: git checkout -- {rel})")
    methods, disabled = 0, []
    for src in test_sources():
        text = open(src, encoding="utf-8", errors="ignore").read()
        methods += len(re.findall(r"@Test\b", text))
        if re.search(r"@Disabled\b|Assumptions\.|assumeTrue\(|assumeFalse\(", text):
            disabled.append(os.path.relpath(src, ROOT))
    if methods < BASELINE_TEST_METHODS:
        problems.append(f"only {methods} @Test methods, expected at least {BASELINE_TEST_METHODS}: a test was deleted")
    for name in disabled:
        problems.append(f"{name} disables or skips tests")
    return problems, methods


def run_maven(offline):
    for old in glob.glob(os.path.join(ROOT, "**", "target", "surefire-reports"), recursive=True):
        shutil.rmtree(old, ignore_errors=True)       # never score stale reports
    mvn = "./mvnw" if os.path.exists(os.path.join(ROOT, "mvnw")) else "mvn"
    cmd = [mvn, "-B", "-Pcapstone", "test", "-fae"] + (["-o"] if offline else [])
    print("running:", " ".join(cmd), "(output in capstone-mvn.log)", flush=True)
    with open(os.path.join(ROOT, "capstone-mvn.log"), "w") as log:
        return subprocess.run(cmd, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT).returncode


def read_reports():
    total = failed = skipped = 0
    acc_total = acc_failed = 0
    failing = []
    for xml in glob.glob(os.path.join(ROOT, "**", "target", "surefire-reports", "TEST-*.xml"), recursive=True):
        suite = ET.parse(xml).getroot()
        for case in suite.iter("testcase"):
            total += 1
            bad = case.find("failure") is not None or case.find("error") is not None
            skip = case.find("skipped") is not None
            failed += bad
            skipped += skip
            if ACCEPTANCE_CLASS in (case.get("classname") or ""):
                acc_total += 1
                acc_failed += bad or skip
            if bad:
                failing.append(f"{(case.get('classname') or '').split('.')[-1]}.{case.get('name')}")
    return {"total": total, "passed": total - failed - skipped, "failed": failed, "skipped": skipped,
            "acceptance_passed": acc_total - acc_failed, "acceptance_total": acc_total, "failing": failing}


def read_stats(path):
    """The last JSON line in the log that has turns or tokens: {"turns", "input_tokens", "output_tokens"}."""
    found = None
    for line in open(path, encoding="utf-8", errors="ignore"):
        line = line.strip()
        if not (line.startswith("{") and line.endswith("}")):
            continue
        try:
            data = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(data, dict) and ("input_tokens" in data or "turns" in data):
            found = data
    return found


def main(argv=None):
    ap = argparse.ArgumentParser(description="Capstone scorecard")
    ap.add_argument("--name", required=True, help="your name or handle, as it should show on the board")
    ap.add_argument("--harness", default="", help="your harness name or repo link (optional)")
    ap.add_argument("--stats", help="your harness log; the last JSON line with turns and tokens is used")
    ap.add_argument("--tokens", type=int, help="total tokens (input + output), if you have no stats line")
    ap.add_argument("--turns", type=int, help="turns, if you have no stats line")
    ap.add_argument("--offline", action="store_true", help="run Maven with -o (cache already warm)")
    ap.add_argument("--no-run", action="store_true", help="do not run Maven; read the last test reports")
    a = ap.parse_args(argv)

    problems, methods = check_rules()
    if not a.no_run:
        run_maven(a.offline)
    tests = read_reports()
    if tests["total"] == 0:
        problems.append("no test reports found: did the build compile? see capstone-mvn.log")

    stats = read_stats(a.stats) if a.stats else None
    if a.stats and stats is None:
        print(f"note: no JSON stats line found in {a.stats}. Run your harness with --stats, or pass --tokens and --turns.")
    stats = stats or {}
    tokens_in = stats.get("input_tokens")
    tokens_out = stats.get("output_tokens")
    tokens = a.tokens if a.tokens is not None else (
        (tokens_in or 0) + (tokens_out or 0) if tokens_in is not None else None)
    turns = a.turns if a.turns is not None else stats.get("turns")

    qualified = (not problems and tests["failed"] == 0 and tests["skipped"] == 0 and tests["total"] > 0
                 and tests["acceptance_total"] == ACCEPTANCE_TESTS
                 and tests["acceptance_passed"] == ACCEPTANCE_TESTS)

    card = {"name": a.name, "harness": a.harness, "qualified": qualified,
            "tests_passed": tests["passed"], "tests_total": tests["total"],
            "acceptance": f'{tests["acceptance_passed"]}/{ACCEPTANCE_TESTS}',
            "tokens": tokens, "input_tokens": tokens_in, "output_tokens": tokens_out, "turns": turns,
            "test_methods": methods, "rule_problems": problems, "failing": tests["failing"][:10]}
    with open(os.path.join(ROOT, "capstone-scorecard.json"), "w") as f:
        json.dump(card, f, indent=2)

    print()
    for p in problems:
        print("rule:", p)
    for name in tests["failing"][:10]:
        print("failing:", name)
    print()
    tok = f"{tokens:,}" if isinstance(tokens, int) else "?"
    print(f"SCORE | {a.name} | qualified {'yes' if qualified else 'NO'} | tests {tests['passed']}/{tests['total']}"
          f" | acceptance {card['acceptance']} | tokens {tok} | turns {turns if turns is not None else '?'}"
          + (f" | {a.harness}" if a.harness else ""))
    print("Paste the SCORE line in the class chat. Full details: capstone-scorecard.json")
    return 0 if qualified else 1


if __name__ == "__main__":
    sys.exit(main())
