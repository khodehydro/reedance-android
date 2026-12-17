#!/usr/bin/env python3
"""Bundle the "504 Essential Words" lessons for the English Learn section.

Source: khodehydro/reednace-contents-doc, folder `en/504-words/Lesson NN/Lesson NN.rddraft.json`
(42 Studio drafts, 12 core words each). Only what the app shows is kept: the 12 core word cards,
the 12 learning sentences and the story with their word tokens (surface, Persian gloss, lexemeId — tapping a
word shows its meaning; the core words are bold), a light glossary of the lesson's other cards (lemma, meaning,
pronunciation, part of speech), sentences & expressions (one list with `kind`, also used to translate order questions) and the 15 questions.
English glosses, the other cards' tables/examples and the curation metadata are dropped.

Usage: python3 scripts/import_504_words.py /path/to/reednace-contents-doc [commit]
Writes android/app/src/main/assets/vocab504.json (compact, UTF-8).
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = ROOT / 'android/app/src/main/assets/vocab504.json'
LESSONS = 42
WORDS_PER_LESSON = 12


def pick(obj, *keys):
    return {k: obj[k] for k in keys if obj.get(k) not in (None, '', [])}


def tokens(line):
    return [pick(t, 'surface', 'translationFa', 'lexemeId') for t in line.get('tokens', [])]


def glossary(draft, core):
    ids = {w['lexemeId'] for w in core}
    return [pick(card, 'lexemeId', 'lemma', 'translationFa', 'ipa', 'faReading', 'partFa', 'partEn')
            for card in draft['vocabulary'] if card.get('lexemeId') and card['lexemeId'] not in ids]


def core_words(draft, count=WORDS_PER_LESSON):
    table = draft['vocabularyTables'][0]
    assert 'Core' in table['titleEn'], table['titleEn']
    by_lemma = {}
    for card in draft['vocabulary']:
        by_lemma.setdefault(card['lemma'].lower(), card)
        by_lemma.setdefault(card.get('normalizedKey', '').lower(), card)
    words = []
    for row in table['rows']:
        card = by_lemma[row[0].lower()]
        words.append(pick(card, 'lexemeId', 'lemma', 'translationFa', 'translationEn', 'ipa', 'faReading',
                          'partFa', 'partEn', 'example', 'tables', 'synonyms', 'antonyms'))
    assert len(words) == count, (draft['songId'], len(words))
    return words


def lesson(number, draft, count=WORDS_PER_LESSON):
    gap = re.compile('_{2,}')
    for q in draft['questions']:
        if q['type'] == 'typing':
            assert q.get('accepted') and len(gap.findall(q.get('context', ''))) == 1, q['id']
    story = draft['story']
    core = core_words(draft, count)
    return {
        'number': number,
        'songId': draft['songId'],
        'title': draft['title'],
        'level': draft['level'],
        'locale': draft.get('locale', 'en-US'),
        'targetLanguage': 'en',
        'lyrics': [{**pick(line, 'id', 'text', 'translationFa', 'translationEn'), 'tokens': tokens(line)}
                   for line in draft['lyrics']],
        'vocabulary': core,
        'glossary': glossary(draft, core),
        # Studio 1.0.74: one "Sentences & expressions" list, each item with its kind (an old draft's idioms first).
        'sentences': [{**pick(i, 'id'), 'kind': i.get('kind', 'idiom'),
                       **pick(i, 'text', 'translationFa', 'translationEn', 'contextFa', 'contextEn', 'lineId')}
                      for i in draft.get('idioms', [])]
                     + [{**pick(s, 'id'), 'kind': s.get('kind', 'sentence'),
                         **pick(s, 'text', 'translationFa', 'translationEn', 'literalFa', 'literalEn', 'contextFa', 'contextEn', 'lineId')}
                        for s in draft.get('sentences', [])],
        'questions': draft['questions'],
        'story': {
            'title': story['title'],
            'pages': [[{**pick(line, 'id', 'text', 'translationFa'), 'tokens': tokens(line)} for line in page['lines']]
                      for page in story['pages']],
        },
    }


def main():
    source = pathlib.Path(sys.argv[1]) / 'en/504-words'
    commit = sys.argv[2] if len(sys.argv) > 2 else ''
    lessons, credits = [], {}
    for n in range(1, LESSONS + 1):
        draft = json.loads((source / f'Lesson {n:02d}/Lesson {n:02d}.rddraft.json').read_text('utf-8'))
        assert draft['draftSchemaVersion'] == 1 and draft['targetLanguage'] == 'en'
        credits = draft.get('credits', credits)
        lessons.append(lesson(n, draft))
    words = [w['lemma'].lower() for l in lessons for w in l['vocabulary']]
    assert len(words) == LESSONS * WORDS_PER_LESSON
    data = {
        'formatVersion': 2,
        'source': {'repository': 'khodehydro/reednace-contents-doc', 'path': 'en/504-words', 'commit': commit},
        'noticeFa': credits.get('noticeFa', ''),
        'noticeEn': credits.get('noticeEn', ''),
        'lessons': lessons,
    }
    OUT.write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
    print(f'{OUT.relative_to(ROOT)}: {len(lessons)} lessons, {len(words)} words, {OUT.stat().st_size / 1e6:.2f} MB')


if __name__ == '__main__':
    main()
