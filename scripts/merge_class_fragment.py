#!/usr/bin/env python3
"""Merge the Studio 1.0.46 song-class fragment into lesson v1 (docs/interop/SONG_CLASS_FA.md §10.1).

`properties` go into the root properties, `$defs` into `$defs`, and every `patchDefs.<name>.properties` into
`$defs.<name>.properties` (media gains classTeacher/classModel). The existing file is edited as text so its
hand-made layout is kept; each new definition is written on one line. Re-running is a no-op.

    python3 scripts/merge_class_fragment.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parents[1]
FRAGMENT = ROOT / 'contracts/v1/fragments/lesson-class.fragment.json'
TARGETS = [ROOT / 'contracts/v1/lesson.schema.json', ROOT / 'android/app/src/main/assets/lesson.schema.json']


def line(value):
    return json.dumps(value, ensure_ascii=False, separators=(', ', ': '))


def merge(text: str, fragment: dict) -> str:
    schema = json.loads(text)
    if 'class' in schema['properties']:
        return text
    # Root property, after the last existing one (`release`).
    anchor = '    "release": { "$ref": "#/$defs/release" }\n  },\n'
    assert text.count(anchor) == 1
    props = ''.join(f',\n    "{k}": {line(v)}' for k, v in fragment['properties'].items())
    text = text.replace(anchor, anchor[:-len('\n  },\n')] + props + '\n  },\n')
    # media gains classTeacher / classModel, after storyAudio (the last media property).
    media = fragment['patchDefs']['media']['properties']
    story = next(l for l in text.splitlines(keepends=True) if l.startswith('        "storyAudio": {'))
    assert text.count(story) == 1 and story.endswith('}\n')
    extra = ''.join(f',\n        "{k}": {line(v)}' for k, v in media.items())
    text = text.replace(story, story[:-1] + extra + '\n')
    # Class definitions at the end of $defs.
    end = '\n  }\n}\n'
    assert text.endswith(end)
    defs = ''.join(f',\n    "{k}": {line(v)}' for k, v in fragment['$defs'].items())
    text = text[:-len(end)] + defs + end
    merged = json.loads(text)
    expected = schema
    expected['properties'].update(fragment['properties'])
    expected['$defs'].update(fragment['$defs'])
    for name, patch in fragment['patchDefs'].items():
        expected['$defs'][name]['properties'].update(patch['properties'])
    assert merged == expected
    return text


def main():
    fragment = json.loads(FRAGMENT.read_text())
    for target in TARGETS:
        merged = merge(target.read_text(), fragment)
        target.write_text(merged)
        print(target.relative_to(ROOT), len(merged.encode()), 'bytes')


if __name__ == '__main__':
    main()
