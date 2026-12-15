#!/usr/bin/env python3
"""Merge the practice fragment (speaking questions + "complete while playing") into the contracts.

lesson v1 (contracts/v1/lesson.schema.json and its asset copy, edited as text so the hand-made layout is kept, each
new definition on one line): root `gapFill`, the `$defs`, "speak" in questionBase's type enum and the speak branch at
the end of question.oneOf. ReeView (contracts/reeview/reeview.android.schema.json and its asset copy, plain indent-2
JSON): the speak question only (films have no lyric timeline for gapFill). Re-running is a no-op.

    python3 scripts/merge_practice_fragment.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parents[1]
FRAGMENT = ROOT / 'contracts/v1/fragments/lesson-practice.fragment.json'
LESSON = [ROOT / 'contracts/v1/lesson.schema.json', ROOT / 'android/app/src/main/assets/lesson.schema.json']
REEVIEW = [ROOT / 'contracts/reeview/reeview.android.schema.json', ROOT / 'android/app/src/main/assets/reeview.schema.json']


def line(value):
    return json.dumps(value, ensure_ascii=False, separators=(', ', ': '))


def expected(schema, fragment, with_gaps=True):
    schema = json.loads(json.dumps(schema))
    if with_gaps:
        schema['properties'].update(fragment['properties'])
        schema['$defs'].update(fragment['$defs'])
    else:
        schema['$defs']['speakQuestion'] = fragment['$defs']['speakQuestion']
    schema['$defs']['questionBase']['properties']['type']['enum'] += fragment['questionTypes']
    schema['$defs']['question']['oneOf'] += fragment['questionBranches']
    return schema


def merge_lesson(text, fragment):
    schema = json.loads(text)
    if 'gapFill' in schema['properties']:
        return text
    anchor = '    "voices": {"$ref": "#/$defs/voices"}\n  },\n'
    assert text.count(anchor) == 1
    props = ''.join(f',\n    "{k}": {line(v)}' for k, v in fragment['properties'].items())
    text = text.replace(anchor, anchor[:-len('\n  },\n')] + props + '\n  },\n')
    enum = '        "type": { "enum": ["choice", "match", "order", "typing"] },\n'
    assert text.count(enum) == 1
    types = ', '.join(json.dumps(t) for t in ['choice', 'match', 'order', 'typing'] + fragment['questionTypes'])
    text = text.replace(enum, f'        "type": {{ "enum": [{types}] }},\n')
    # The last oneOf branch of question (typing) ends right before "choiceOption".
    close = '          } ], "unevaluatedProperties": false\n        }\n      ]\n    },\n    "choiceOption": {\n'
    assert text.count(close) == 1
    branches = ''.join(f',\n        {line(b)}' for b in fragment['questionBranches'])
    text = text.replace(close, close.replace('        }\n      ]\n', '        }' + branches + '\n      ]\n', 1))
    end = '\n  }\n}\n'
    assert text.endswith(end)
    defs = ''.join(f',\n    "{k}": {line(v)}' for k, v in fragment['$defs'].items())
    text = text[:-len(end)] + defs + end
    assert json.loads(text) == expected(schema, fragment)
    return text


def merge_reeview(text, fragment):
    schema = json.loads(text)
    if 'speakQuestion' in schema['$defs']:
        return text
    merged = expected(schema, fragment, with_gaps=False)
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
