#!/usr/bin/env python3
"""Merge the Studio 1.0.62 `access` fragment into lesson v1 (ANDROID_PACKS_HANDOFF_FA.md part A, PREMIUM_ACCESS_ANDROID_FA.md).

`properties` go into the root properties, `$defs` into `$defs`, and `required` is appended to the root `required`:
a lesson.json without `access` is refused. ReeView's schema already carries the same block (Studio's copy).
Both lesson copies are written as indent-2 JSON, like scripts/merge_practice_fragment.py. Re-running is a no-op.

    python3 scripts/merge_access_fragment.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parents[1]
FRAGMENT = ROOT / 'contracts/v1/fragments/lesson-access.fragment.json'
LESSON = [ROOT / 'contracts/v1/lesson.schema.json', ROOT / 'android/app/src/main/assets/lesson.schema.json']


def expected(schema, fragment):
    schema = json.loads(json.dumps(schema))
    for key, value in fragment['properties'].items():
        schema['properties'].setdefault(key, value)
    for key, value in fragment['$defs'].items():
        schema['$defs'].setdefault(key, value)
    schema['required'] += [key for key in fragment['required'] if key not in schema['required']]
    return schema


def main():
    fragment = json.loads(FRAGMENT.read_text())
    for target in LESSON:
        target.write_text(json.dumps(expected(json.loads(target.read_text()), fragment), indent=2, ensure_ascii=False) + '\n')
        print(target.relative_to(ROOT), target.stat().st_size, 'bytes')


if __name__ == '__main__':
    main()
