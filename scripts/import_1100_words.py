#!/usr/bin/env python3
"""Bundle "1100 Words You Need to Know" (Barron's, 7th Ed.) for the English Learn section, like 504 Words.

Source: khodehydro/reednace-contents-doc, folder `en/1100-words/Week WW - Day D/Week WW - Day D.rddraft.json`
(184 Studio drafts: 46 weeks x 4 days, 5 core words each). Each lesson is kept exactly as for 504 Words
(see import_504_words.lesson) but written to its own file, so the app never parses all 184 at once:

  android/app/src/main/assets/vocab1100/index.json      lesson list + the core words (list, SpellPad)
  android/app/src/main/assets/vocab1100/<songId>.json   one lesson (words, sentences, story, questions)

Usage: python3 scripts/import_1100_words.py /path/to/reednace-contents-doc [commit]
"""
import importlib.util
import json
import pathlib
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = ROOT / 'android/app/src/main/assets/vocab1100'
WEEKS = 46
DAYS = 4
WORDS_PER_LESSON = 5

spec = importlib.util.spec_from_file_location('import_504_words', ROOT / 'scripts/import_504_words.py')
base = importlib.util.module_from_spec(spec)
spec.loader.exec_module(base)


def main():
    source = pathlib.Path(sys.argv[1]) / 'en/1100-words'
    commit = sys.argv[2] if len(sys.argv) > 2 else ''
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)
    index, credits, total = [], {}, 0
    for week in range(1, WEEKS + 1):
        for day in range(1, DAYS + 1):
            name = f'Week {week:02d} - Day {day}'
            draft = json.loads((source / name / f'{name}.rddraft.json').read_text('utf-8'))
            assert draft['draftSchemaVersion'] == 1 and draft['targetLanguage'] == 'en'
            number = (week - 1) * DAYS + day
            credits = draft.get('credits', credits)
            lesson = base.lesson(number, draft, WORDS_PER_LESSON)
            lesson.update({'week': week, 'day': day})
            song_id = lesson['songId']
            assert song_id == f'en-1100-words-w{week:02d}-d{day}', song_id
            (OUT / f'{song_id}.json').write_text(json.dumps(lesson, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
            total += (OUT / f'{song_id}.json').stat().st_size
            index.append({
                'number': number, 'week': week, 'day': day, 'songId': song_id, 'level': lesson['level'],
                'storyTitle': lesson['story']['title'],
                'words': [base.pick(w, 'lexemeId', 'lemma', 'translationFa', 'translationEn') for w in lesson['vocabulary']],
            })
    data = {
        'formatVersion': 1,
        'source': {'repository': 'khodehydro/reednace-contents-doc', 'path': 'en/1100-words', 'commit': commit},
        'noticeFa': credits.get('noticeFa', ''),
        'noticeEn': credits.get('noticeEn', ''),
        'lessons': index,
    }
    (OUT / 'index.json').write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
    words = sum(len(l['words']) for l in index)
    print(f'{OUT.relative_to(ROOT)}: {len(index)} lessons, {words} words, index {(OUT / "index.json").stat().st_size / 1e3:.0f} kB, '
          f'lessons {total / 1e6:.2f} MB')


if __name__ == '__main__':
    main()
