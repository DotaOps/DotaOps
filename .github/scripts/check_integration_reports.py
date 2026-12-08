"""Fails the backend CI job when the Postgres integration run skipped a test or left a class out.

44. Razširi backend security, concurrency in recovery teste: the integration suite is release-blocking only if every
class actually ran. Usage, from backend/:

    python3 ../.github/scripts/check_integration_reports.py target/surefire-reports src/test/java
"""

import re
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

ABSTRACT = re.compile(r"^\s*(public\s+)?abstract\s+class\b", re.MULTILINE)
PACKAGE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.MULTILINE)


def expected_classes(sources: Path) -> set[str]:
    classes = set()
    for path in sources.rglob("*IntegrationTest.java"):
        text = path.read_text(encoding="utf-8")
        if ABSTRACT.search(text):
            continue
        package = PACKAGE.search(text)
        classes.add(f"{package.group(1)}.{path.stem}" if package else path.stem)
    return classes


def main(reports: Path, sources: Path) -> int:
    expected = expected_classes(sources)
    problems = []
    seen = set()
    totals = {"tests": 0, "skipped": 0, "failures": 0, "errors": 0}
    for report in sorted(reports.glob("TEST-*.xml")):
        suite = ElementTree.parse(report).getroot()
        name = suite.get("name", report.stem.removeprefix("TEST-"))
        if name not in expected:
            continue
        seen.add(name)
        counts = {key: int(suite.get(key, "0")) for key in totals}
        for key, value in counts.items():
            totals[key] += value
        if counts["tests"] == 0:
            problems.append(f"{name} ran no tests")
        if counts["skipped"]:
            skipped = [case.get("name") for case in suite.iter("testcase") if case.find("skipped") is not None]
            problems.append(f"{name} skipped {counts['skipped']}: {', '.join(skipped)}")
    for name in sorted(expected - seen):
        problems.append(f"{name} has no report, so it never ran")

    print(
        f"{len(seen)}/{len(expected)} integration classes, {totals['tests']} tests, "
        f"{totals['skipped']} skipped, {totals['failures']} failed, {totals['errors']} errors"
    )
    for problem in problems:
        print(f"::error::{problem}")
    return 1 if problems or not expected else 0


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(Path(sys.argv[1]), Path(sys.argv[2])))
