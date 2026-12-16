#!/usr/bin/env python3
"""Merge the practice fragment v2 (Studio 1.0.62, ANDROID_PACKS_HANDOFF_FA.md §B5) into the contracts.

lesson v1 (contracts/v1/lesson.schema.json and its asset copy): root `gapFill` and `echo`, the `$defs`, `listen` in
questionBase, `extraChunks`/`chunksLanguage` on the order branch, "speak" in questionBase's type enum and the speak
branch at the end of question.oneOf. Both copies are written as indent-2 JSON. ReeView
(contracts/reeview/reeview.android.schema.json and its asset copy): the speak question only (films have no lyric
timeline). Re-running is a no-op.

    python3 scripts/merge_practice_fragment.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parents[1]
FRAGMENT = ROOT / 'contracts/v1/fragments/lesson-practice.fragment.json'
LESSON = [ROOT / 'contracts/v1/lesson.schema.json', ROOT / 'android/app/src/main/assets/lesson.schema.json']
REEVIEW = [ROOT / 'contracts/reeview/reeview.android.schema.json', ROOT / 'android/app/src/main/assets/reeview.schema.json']


def expected(schema, fragment, with_gaps=True):
    """ANDROID_PACKS_HANDOFF_FA.md §B5: version 2 adds keys inside existing definitions and replaces the fragment's own definitions; re-runs are no-ops."""
    schema = json.loads(json.dumps(schema))
    if with_gaps:
        for key, value in fragment['properties'].items():
            schema['properties'][key] = value
        for key, value in fragment['$defs'].items():
            schema['$defs'][key] = value
        base = schema['$defs']['questionBase']['properties']
        for key, value in fragment.get('questionBaseProperties', {}).items():
            base[key] = value
        order = next(b for b in schema['$defs']['question']['oneOf']
                     if 'allOf' in b and b['allOf'][1]['properties'].get('type') == {'const': 'order'})
        for key, value in fragment.get('orderProperties', {}).items():
            order['allOf'][1]['properties'][key] = value
    else:
        schema['$defs']['speakQuestion'] = fragment['$defs']['speakQuestion']
    enum = schema['$defs']['questionBase']['properties']['type']['enum']
    enum += [t for t in fragment['questionTypes'] if t not in enum]
    branches = schema['$defs']['question']['oneOf']
    branches += [b for b in fragment['questionBranches'] if b not in branches]
    return schema


def merge_lesson(text, fragment):
    merged = expected(json.loads(text), fragment)
    # Version 2 adds keys inside existing definitions, so the text-anchor edits of version 1 no longer fit:
    # both copies are re-serialised the same way (the layout changes once, the content is the merge).
    return json.dumps(merged, indent=2, ensure_ascii=False) + '\n'


def merge_reeview(text, fragment):
    merged = expected(json.loads(text), fragment, with_gaps=False)
    return json.dumps(merged, indent=2, ensure_ascii=False) + '\n'


def main():
    fragment = json.loads(FRAGMENT.read_text())
    for target in LESSON:
        target.write_text(merge_lesson(target.read_text(), fragment))
        print(target.relative_to(ROOT), target.stat().st_size, 'bytes')
    for target in REEVIEW:
        target.write_text(merge_reeview(target.read_text(), fragment))
        print(target.relative_to(ROOT), target.stat().st_size, 'bytes')


if __name__ == '__main__':
    main()
