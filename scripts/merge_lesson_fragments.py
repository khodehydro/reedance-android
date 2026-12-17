#!/usr/bin/env python3
"""Rebuild Android's lesson schema from the Studio's base schema and its lesson fragments (Studio 1.0.74).

The app's `contracts/v1/lesson.schema.json` and `android/app/src/main/assets/lesson.schema.json` are the desktop's
`contracts/lesson.schema.json` with these merged in (the fragments are the copies in `contracts/v1/fragments/`):

1. lesson-highlights, lesson-release and lesson-voices: each fragment `properties` entry is set as a root property and
   each `$defs` entry as a `$def` of the same name;
2. lesson-story-words: each `defs[name].properties` is added to `$defs[name].properties`;
3. lesson-practice (scripts/merge_practice_fragment.py) and lesson-access (scripts/merge_access_fragment.py).

Both copies are written as indent-2 JSON. Pass the desktop base schema (it is not kept in this repository):

    python3 scripts/merge_lesson_fragments.py ../reedance-desktop/contracts/lesson.schema.json
"""
import importlib.util
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
FRAGMENTS = ROOT / 'contracts/v1/fragments'
LESSON = [ROOT / 'contracts/v1/lesson.schema.json', ROOT / 'android/app/src/main/assets/lesson.schema.json']


def module(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / 'scripts' / f'{name}.py')
    loaded = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(loaded)
    return loaded


def fragment(name):
    return json.loads((FRAGMENTS / f'lesson-{name}.fragment.json').read_text(encoding='utf-8'))


def merged(base):
    schema = json.loads(json.dumps(base))
    for name in ['highlights', 'release', 'voices']:
        part = fragment(name)
        for section in ['properties', '$defs']:
            for key, value in part.get(section, {}).items():
                schema[section][key] = value
    for name, definition in fragment('story-words')['defs'].items():
        for key, value in definition['properties'].items():
            schema['$defs'][name]['properties'][key] = value
    schema = module('merge_practice_fragment').expected(schema, fragment('practice'))
    return module('merge_access_fragment').expected(schema, fragment('access'))


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    text = json.dumps(merged(json.loads(pathlib.Path(sys.argv[1]).read_text(encoding='utf-8'))), indent=2, ensure_ascii=False) + '\n'
    for target in LESSON:
        target.write_text(text, encoding='utf-8')
        print(target.relative_to(ROOT), len(text.encode()), 'bytes')


if __name__ == '__main__':
    main()
