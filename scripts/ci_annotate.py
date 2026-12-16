#!/usr/bin/env python3
"""Turn a failed CI step's essentials into GitHub annotations.

Annotations are readable through the plain REST API (check-runs/<id>/annotations), unlike the raw job log, so a
failure can be diagnosed without the log download. Usage:

    python3 scripts/ci_annotate.py <title> <file> [<file> ...]

Each file is scanned for the useful lines (Kotlin/Java compiler errors, failed tasks, Gradle's "What went wrong"
block, failed unit tests, lint issues); a JUnit XML or lint text report is read whole. Nothing is printed when the
files are missing, so it is safe in an `if: failure()` step.
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

CHUNK = 3000  # longer annotation messages get cut by GitHub
LEVELS = ['error'] * 10 + ['warning'] * 10 + ['notice'] * 10  # GitHub keeps 10 of each kind per step


def escape(text: str) -> str:
    return text.replace('%', '%25').replace('\r', '').replace('\n', '%0A')


def useful_lines(text: str) -> list[str]:
    lines = text.splitlines()
    keep: list[str] = []
    for i, line in enumerate(lines):
        if line.startswith('* What went wrong:'):
            keep.extend(lines[i:i + 25])
        elif line.startswith('e: '):
            keep.append(line)
        elif re.search(r'(error:|FAILED$|> Task .* FAILED|Could not resolve|Lint found|BUILD FAILED|Failed to|Exception:)', line):
            keep.extend(lines[max(0, i - 1):i + 4])
    seen, unique = set(), []
    for line in keep:
        if line not in seen:
            seen.add(line)
            unique.append(line)
    return unique or lines[-120:]


def junit(path: pathlib.Path) -> list[str]:
    out = []
    for case in ET.parse(path).getroot().iter('testcase'):
        for failure in list(case.findall('failure')) + list(case.findall('error')):
            body = (failure.get('message') or '')[:600] + '\n' + '\n'.join((failure.text or '').splitlines()[1:6])
            out.append(f"{case.get('classname')}.{case.get('name')}: {body}")
    return out


def lint_errors(text: str) -> str:
    """Only the Error-level issues of a lint text report, each with its source line (warnings stay in the report)."""
    lines = text.splitlines()
    out = []
    for i, line in enumerate(lines):
        if ': Error: ' in line:
            out.append(re.sub(r'^.*/src/', 'src/', line))
            out.extend(l[:200] for l in lines[i + 1:i + 2])
    return '\n'.join(out)


def main() -> None:
    title, files = sys.argv[1], sys.argv[2:]
    parts: list[str] = []
    for name in files:
        for path in sorted(pathlib.Path('.').glob(name)) if any(c in name for c in '*?[') else [pathlib.Path(name)]:
            if not path.is_file():
                continue
            if path.suffix == '.xml' and 'test-results' in str(path):
                parts.extend(junit(path))
            elif 'lint-results' in path.name:
                parts.append(lint_errors(path.read_text(errors='replace')))
            else:
                parts.append('\n'.join(useful_lines(path.read_text(errors='replace'))))
    text = '\n'.join(p for p in parts if p.strip())
    chunks = [text[i:i + CHUNK] for i in range(0, len(text), CHUNK)][:len(LEVELS)]
    for n, (level, chunk) in enumerate(zip(LEVELS, chunks), 1):
        print(f'::{level} title={title} {n}/{len(chunks)}::{escape(chunk)}')


if __name__ == '__main__':
    main()
