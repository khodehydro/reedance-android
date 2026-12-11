#!/usr/bin/env python3
"""Bundle "4000 Essential English Words" (Book 1) for the English Learn section, like 504 / 1100 Words.

Source: khodehydro/reednace-contents-doc
  en/4000-words/Book N/Unit NN/Unit NN.rddraft.json   30 Studio drafts per book, 20 core words each
  en/data/bookN/data.json                             the book's unit list (word list with the part of speech)

Each unit is kept exactly as for 504 Words (import_504_words.lesson), one file per unit like 1100 Words:

  android/app/src/main/assets/vocab4000/bookN/index.json      unit list + the core words (list, SpellPad)
  android/app/src/main/assets/vocab4000/bookN/<songId>.json   one unit (words, sentences, story, questions)

Mechanical defects of the generated drafts are repaired here (and counted in the printed report), so the app never
shows a wrong answer as right:
  * part of speech: the drafts mark every card "word"/«واژه»; the real one comes from the book's word list;
  * "Word meaning" questions: correctId cycles o-1/o-2/o-3 regardless of where the right meaning is; it is set to
    the option carrying the target word's meaning (the explanation names it too);
  * "Word in context" questions asked "which word means «X»?" with X itself among the options (and the same two
    distractors in every question); the options become English words of the unit;
  * story lines with the Persian meaning pasted into the English sentence lose that Persian tail;
  * Lines: the drafts' "The word X means …" definitions are replaced by each word's example sentence (the word used in
    a sentence, bold and blue); 202 placeholder translations ("نمونه‌ای برای کاربرد …") come from
    scripts/data/4000-book1-examples-fa.json, and 5 examples that never use their word are rewritten;
  * word tokens: the drafts repeat the English surface as its "Persian" gloss (and core words carry the whole line's
    translation); core words get their card meaning, other words a gloss from the bundled 504/1100 lessons or none.

Usage: python3 scripts/import_4000_words.py /path/to/reednace-contents-doc [commit] [book]
"""
import collections
import glob
import hashlib
import importlib.util
import json
import pathlib
import re
import shutil
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'android/app/src/main/assets'
UNITS = 30
WORDS_PER_LESSON = 20

spec = importlib.util.spec_from_file_location('import_504_words', ROOT / 'scripts/import_504_words.py')
base = importlib.util.module_from_spec(spec)
spec.loader.exec_module(base)

PARTS = {
    'n.': ('noun', 'اسم'), 'v.': ('verb', 'فعل'), 'adj.': ('adjective', 'صفت'), 'adv.': ('adverb', 'قید'),
    'prep.': ('preposition', 'حرف اضافه'), 'pron.': ('pronoun', 'ضمیر'), 'conj.': ('conjunction', 'حرف ربط'),
}
PERSIAN = re.compile('[\u0600-\u06FF]')
EDGE = '“”"\'’‘.,!?;:()[]'
# Words of the drafts' template sentences that the 504/1100 glosses miss or read in another sense ("means" ≠ mean).
TEMPLATE_GLOSSES = {
    'means': 'یعنی، معنی می‌دهد', 'meaning': 'معنی، مفهوم', 'vocabulary': 'واژگان', 'discussed': 'گفت‌وگو کرد، بحث کرد',
    'unit': 'واحد، درس', 'spelling': 'املا، هجی', 'example': 'مثال، نمونه', 'examples': 'مثال‌ها، نمونه‌ها',
    'learner': 'زبان‌آموز', 'learners': 'زبان‌آموزان', 'context': 'بافت، زمینهٔ جمله', 'translation': 'ترجمه',
    'happens': 'رخ می‌دهد', 'word': 'واژه', 'words': 'واژه‌ها', 'card': 'کارت', 'cards': 'کارت‌ها',
}


def bare(surface):
    return surface.strip().strip(EDGE).lower()


def song_glosses():
    """surface → the most frequent Persian gloss in the bundled 504 and 1100 lessons."""
    counts = collections.defaultdict(collections.Counter)
    lessons = json.loads((ASSETS / 'vocab504.json').read_text('utf-8'))['lessons']
    lessons += [json.loads(pathlib.Path(f).read_text('utf-8')) for f in sorted(glob.glob(str(ASSETS / 'vocab1100/en-*.json')))]
    for lesson in lessons:
        for line in lesson['lyrics'] + [line for page in lesson['story']['pages'] for line in page]:
            for token in line['tokens']:
                word, fa = bare(token['surface']), token.get('translationFa', '').strip()
                if word and fa and fa.lower() != word and PERSIAN.search(fa) and len(fa) < 40:
                    counts[word][fa] += 1
    return {word: c.most_common(1)[0][0] for word, c in counts.items()}


def book_parts(data, unit):
    """Headwords of one unit in the book's order with their part of speech (`<em>v.</em>`)."""
    reading = data['flashcard'][unit - 1]['reading']
    found = re.findall(r'<li img="[^"]*" pro="[^"]*" word="([^"]*)"><div><em>([^<]*)</em>', reading)
    return [(word.strip(), part.strip()) for word, part in found]


def pick_distractors(words, target, seed, count=2):
    others = [w for w in words if w['lexemeId'] != target['lexemeId']]
    ranked = sorted(others, key=lambda w: hashlib.sha256(f'{seed}|{w["lexemeId"]}'.encode()).hexdigest())
    return ranked[:count]


class Report(collections.Counter):
    pass


def repair(lesson, unit, parts, glosses, report, translations, rewrite):
    words = lesson['vocabulary']
    by_id = {w['lexemeId']: w for w in words}
    by_lemma = {w['lemma'].lower(): w for w in words}
    # Part of speech.
    assert [p[0].lower() for p in parts] == [w['lemma'].lower() for w in words], (unit, parts)
    for word, (_, part) in zip(words, parts):
        en, fa = PARTS[part]
        if word.get('partEn') != en:
            report['partOfSpeech'] += 1
        word['partEn'], word['partFa'] = en, fa
    # Hand-written fixes (scripts/data/4000-bookN-rewrite.txt): meanings, English definitions, examples.
    edits = rewrite.get(unit, {})
    lesson['topic'] = edits.get('topic', lesson['topic'])
    for lemma, fa in edits.get('fa', {}).items():
        card = by_lemma[lemma.lower()]
        for q in lesson['questions']:
            for option in q['options']:
                if option['fa'] == card['translationFa']:
                    option['fa'] = fa
            for key in ('promptFa', 'explanationFa'):
                q[key] = q[key].replace(f'«{card["translationFa"]}»', f'«{fa}»')
        card['translationFa'] = fa
        report['meaningFa'] += 1
    for lemma, gloss in edits.get('gloss', {}).items():
        card = by_lemma[lemma.lower()]
        for q in lesson['questions']:
            for option in q['options']:
                if option.get('en') == card.get('translationEn'):
                    option['en'] = gloss
            if card.get('translationEn'):
                for key in ('promptEn', 'explanationEn'):
                    q[key] = q[key].replace(card['translationEn'], gloss)
        card['translationEn'] = gloss
        report['definitionEn'] += 1
    for card in words:
        if card['lemma'].lower() in EXAMPLES:
            text, fa = EXAMPLES[card['lemma'].lower()]
            card['example'] = {'text': text, 'translationFa': fa, 'translationEn': text}
            report['exampleReplaced'] += 1
    for lemma, (text, fa) in edits.get('examples', {}).items():
        by_lemma[lemma.lower()]['example'] = {'text': text, 'translationFa': fa, 'translationEn': text}
        report['exampleRewritten'] += 1
    # Questions.
    for q in lesson['questions']:
        assert q['type'] == 'choice', q['id']
        target = by_id[q['relatedLexemeIds'][0]]
        if q.get('skillEn') == 'Word meaning':
            right = [o for o in q['options'] if o['fa'] == target['translationFa']]
            assert len(right) == 1, (unit, q['id'])
            if q['correctId'] != right[0]['id']:
                report['answerKey'] += 1
            q['correctId'] = right[0]['id']
        elif q.get('skillEn') == 'Word in context':
            seed = f'{lesson["songId"]}|{q["id"]}'
            choices = [target] + pick_distractors(words, target, seed)
            slot = int(hashlib.sha256(seed.encode()).hexdigest(), 16) % len(choices)
            choices.insert(slot, choices.pop(0))
            q['options'] = [{'id': f'o-{i + 1}', 'fa': w['lemma'], 'en': w['lemma']} for i, w in enumerate(choices)]
            q['correctId'] = f'o-{slot + 1}'
            q['promptFa'] = f'کدام واژهٔ انگلیسی به معنی «{target["translationFa"]}» است؟'
            q['promptEn'] = f'Which word means “{target.get("translationEn", target["translationFa"]).rstrip(".")}”?'
            q['explanationFa'] = f'«{target["lemma"]}» یعنی «{target["translationFa"]}».'
            report['contextQuestion'] += 1
        else:
            raise AssertionError((unit, q['id'], q.get('skillEn')))
        assert sum(o['id'] == q['correctId'] for o in q['options']) == 1
    # Story: a real story using all 20 words replaces the drafts' template ("Sara read “X” aloud …").
    if 'story' in edits:
        lesson['story'] = story_from(edits['story'], words, unit)
        report['storyRewritten'] += 1
    # Story lines: drop a Persian tail pasted into the English sentence ("…its meaning: دوربین عکاسی.").
    for page in lesson['story']['pages']:
        for line in page:
            if PERSIAN.search(line['text']):
                head = re.split(r':\s*(?=[^:]*[\u0600-\u06FF])', line['text'], maxsplit=1)[0].rstrip()
                assert not PERSIAN.search(head), line['text']
                line['text'] = head + '.'
                kept, length = [], 0
                for token in line['tokens']:
                    if token['surface'] == ':' or PERSIAN.search(token['surface']):
                        break
                    kept.append(token)
                kept.append({'surface': '.'})
                line['tokens'] = kept
                report['storyLine'] += 1
    # Lines: the words used in a sentence (each card's example), not "The word X means …" definitions.
    lesson['lyrics'] = example_lines(words, report, translations)
    lesson['sentences'] = [x for x in lesson['sentences'] if not x['text'].startswith('The word “')]
    for idiom in lesson['idioms']:
        idiom.pop('lineId', None)
    for q in lesson['questions']:
        q['lineId'] = f'line-{words.index(by_id[q["relatedLexemeIds"][0]]) + 1}'
    # The drafts' five "Word in context" choices (words 11–15) become the 1100 mix: two match rounds and two typed
    # blanks (words 11–20) and one sentence to put in order — 15 questions, every word practised.
    lesson['questions'] = [q for q in lesson['questions'] if q['skillEn'] == 'Word meaning'] + mixed_questions(lesson, words)
    report['questionMixed'] += 5
    # Token glosses; punctuation joins its word ("“agree”", "plan.") like the 504 tokens, so no bare comma is tappable.
    for line in lesson['lyrics'] + [line for page in lesson['story']['pages'] for line in page]:
        line['tokens'] = join_punctuation(line['tokens'], line['text'])
        for token in line['tokens']:
            word = bare(token['surface'])
            card = by_id.get(token.get('lexemeId', ''))
            if card is not None:
                token['translationFa'] = card['translationFa']
                continue
            if not any(c.isalnum() for c in token['surface']):
                token.pop('translationFa', None)
                continue
            gloss = TEMPLATE_GLOSSES.get(word) or glosses.get(word)
            if gloss is None:
                for suffix in ('s', 'es', 'ed', 'd', 'ing'):
                    if word.endswith(suffix) and glosses.get(word[:-len(suffix)]):
                        gloss = glosses[word[:-len(suffix)]]
                        break
            if gloss:
                token['translationFa'] = gloss
                report['tokenGloss'] += 1
            else:
                token.pop('translationFa', None)
                report['tokenWithoutGloss'] += 1


def join_punctuation(tokens, text):
    """Group tokens written without a space between them in the line ("“agree”", "plan.", "seven-day"), so no bare
    comma is tappable; a group keeps its word's gloss (the core word's, if it has one)."""
    groups, at = [], 0
    for token in tokens:
        found = text.find(token['surface'], at)
        if found < 0:
            raise AssertionError((text, token['surface']))
        if groups and found == at:
            groups[-1].append(token)
        else:
            groups.append([token])
        at = found + len(token['surface'])
    out = []
    for group in groups:
        words = [t for t in group if any(c.isalnum() for c in t['surface'])]
        head = next((t for t in words if t.get('lexemeId')), words[0] if words else group[0])
        out.append({**head, 'surface': ''.join(t['surface'] for t in group)})
    return out


# Examples of the drafts that do not use their word (bad, meat, jail) or hide it in a compound (bedsheets,
# sky-diving): replaced with plain sentences that do.
EXAMPLES = {
    'bad': ('Eating too much sugar is bad for your teeth.', 'خوردن قند زیاد برای دندان‌هایت بد است.'),
    'sheet': ('Please put a clean sheet on the bed.', 'لطفاً یک ملحفهٔ تمیز روی تخت پهن کن.'),
    'meat': ('My father cooks meat and rice for dinner on Fridays.', 'پدرم جمعه‌ها برای شام گوشت و برنج می‌پزد.'),
    'dive': ('The boy likes to dive into the cool pool.', 'پسر دوست دارد در استخر خنک شیرجه بزند.'),
    'jail': ('The thief spent two years in jail.', 'دزد دو سال در زندان ماند.'),
}


def load_rewrite(path):
    """The hand-written fixes, one unit after `@ N`:
      f | lemma | Persian meaning        g | lemma | English definition
      e | lemma | example | its Persian translation
      t | story title | Persian title    s | story line | Persian line    p (new story page)
      u | unit topic (a typo in the drafts' title)"""
    units, unit = {}, None
    for raw in path.read_text('utf-8').splitlines():
        line = raw.strip()
        if not line or line.startswith('#'):
            continue
        if line.startswith('@'):
            unit = units.setdefault(int(line[1:]), {})
            continue
        tag, *fields = [f.strip() for f in line.split('|')]
        if tag == 'f':
            unit.setdefault('fa', {})[fields[0]] = fields[1]
        elif tag == 'g':
            unit.setdefault('gloss', {})[fields[0]] = fields[1]
        elif tag == 'e':
            unit.setdefault('examples', {})[fields[0]] = (fields[1], fields[2])
        elif tag == 'u':
            unit['topic'] = fields[0]
        elif tag == 't':
            unit['story'] = {'title': fields[0], 'titleFa': fields[1], 'pages': [[]]}
        elif tag == 's':
            unit['story']['pages'][-1].append((fields[0], fields[1]))
        elif tag == 'p':
            unit['story']['pages'].append([])
        else:
            raise AssertionError(raw)
    return units


def mark(text, words):
    """Space tokens of a sentence; a token that is a form of one of the unit's words carries its lexemeId."""
    tokens, phrase = [], None
    for surface in text.split():
        word, token = bare(surface), {'surface': surface}
        for card in words:
            parts = card['lemma'].lower().split()
            if word in word_forms(parts[0]) or (phrase is card and word in parts[1:]):
                token['lexemeId'] = card['lexemeId']
                phrase = card if len(parts) > 1 else None
                break
        tokens.append(token)
    return tokens


def story_from(story, words, unit):
    pages = []
    for p, page in enumerate(story['pages'], 1):
        lines = []
        for n, (text, fa) in enumerate(page, 1):
            lines.append({'id': f'story-{p}-{n}', 'text': text, 'translationFa': fa, 'tokens': mark(text, words)})
        pages.append(lines)
    used = {t.get('lexemeId') for page in pages for line in page for t in line['tokens']}
    missing = [w['lemma'] for w in words if w['lexemeId'] not in used]
    assert not missing, (unit, missing)
    return {'title': story['title'], 'titleFa': story['titleFa'], 'pages': pages}


def mixed_questions(lesson, words):
    song, lines = lesson['songId'], {line['id']: line for line in lesson['lyrics']}
    out = []

    def match(group):
        pairs = [{'id': w['lemma'].lower().replace(' ', '-'), 'text': w['lemma'], 'fa': w['translationFa'],
                  'en': w.get('translationEn', ''), 'lexemeId': w['lexemeId']} for w in group]
        return {
            'id': f'q-{11 + len(out)}', 'type': 'match', 'skillFa': 'تطبیق واژه', 'skillEn': 'Word matching',
            'promptFa': 'هر واژه را به معنی فارسی‌اش وصل کن.', 'promptEn': 'Match each word to its Persian meaning.',
            'explanationFa': '، '.join(f'{p["text"]}={p["fa"]}' for p in pairs),
            'explanationEn': '; '.join(f'{p["text"]}={p["en"]}' for p in pairs),
            'lineId': f'line-{words.index(group[0]) + 1}', 'pairs': pairs,
            'relatedLexemeIds': [w['lexemeId'] for w in group],
        }

    def typing(number):
        card, line = words[number - 1], lines[f'line-{number}']
        hit = next(i for i, t in enumerate(line['tokens']) if t.get('lexemeId') == card['lexemeId'])
        surface = line['tokens'][hit]['surface']
        word = re.sub(r"^[^\w]+|[^\w'’-]+$|[’']s$", '', surface)
        context = ' '.join(surface.replace(word, '____', 1) if i == hit else t['surface'] for i, t in enumerate(line['tokens']))
        return {
            'id': f'q-{11 + len(out)}', 'type': 'typing', 'skillFa': 'تکمیل جمله', 'skillEn': 'Fill in the blank',
            'promptFa': f'جای خالی را با واژهٔ درس به معنی «{card["translationFa"]}» پر کن.',
            'promptEn': 'Type the missing lesson word.', 'context': context, 'accepted': [word],
            'translationFa': line['translationFa'],
            'explanationFa': f'«{word}» — {line["translationFa"]}', 'explanationEn': f'“{word}”: {line["text"]}',
            'lineId': line['id'], 'relatedLexemeIds': [card['lexemeId']],
        }

    out.append(match(words[10:14]))
    out.append(match(words[14:18]))
    out.append(typing(19))
    out.append(typing(20))
    candidates = [l for l in lesson['lyrics'][:18] if 6 <= len(l['tokens']) <= 12] or lesson['lyrics']
    line = sorted(candidates, key=lambda l: hashlib.sha256(f'{song}|order|{l["id"]}'.encode()).hexdigest())[0]
    tokens = [t['surface'] for t in line['tokens']]
    cut = [0, len(tokens) // 3, 2 * len(tokens) // 3, len(tokens)]
    out.append({
        'id': 'q-15', 'type': 'order', 'skillFa': 'ترتیب جمله', 'skillEn': 'Sentence order',
        'promptFa': 'تکه‌ها را مرتب کن تا جملهٔ درست ساخته شود.', 'promptEn': 'Put the chunks in order to rebuild the sentence.',
        'explanationFa': f'ترتیب درست: {line["text"]}', 'explanationEn': f'Correct order: {line["text"]}',
        'translationFa': line['translationFa'], 'lineId': line['id'],
        'chunks': [{'id': f'c-{i + 1}', 'text': ' '.join(tokens[cut[i]:cut[i + 1]])} for i in range(3)],
        'presentationOrder': ['c-3', 'c-1', 'c-2'],
    })
    return out


IRREGULAR = {
    'be': 'am is are was were been being', 'begin': 'began begun', 'bring': 'brought', 'build': 'built', 'buy': 'bought',
    'catch': 'caught', 'choose': 'chose chosen', 'come': 'came', 'do': 'did done does', 'draw': 'drew drawn',
    'drink': 'drank drunk', 'drive': 'drove driven', 'eat': 'ate eaten', 'fall': 'fell fallen', 'feel': 'felt',
    'fight': 'fought', 'find': 'found', 'fly': 'flew flown flies', 'forget': 'forgot forgotten', 'get': 'got gotten',
    'give': 'gave given', 'go': 'went gone goes', 'grow': 'grew grown', 'hang': 'hung', 'have': 'had has',
    'hear': 'heard', 'hide': 'hid hidden', 'hold': 'held', 'keep': 'kept', 'know': 'knew known', 'lay': 'laid',
    'lead': 'led', 'leave': 'left', 'lend': 'lent', 'lose': 'lost', 'make': 'made', 'mean': 'meant', 'meet': 'met',
    'pay': 'paid', 'ride': 'rode ridden', 'ring': 'rang rung', 'rise': 'rose risen', 'run': 'ran', 'say': 'said',
    'see': 'saw seen', 'sell': 'sold', 'send': 'sent', 'shake': 'shook shaken', 'shine': 'shone', 'shoot': 'shot',
    'sing': 'sang sung', 'sit': 'sat', 'sleep': 'slept', 'speak': 'spoke spoken', 'spend': 'spent', 'stand': 'stood',
    'steal': 'stole stolen', 'stick': 'stuck', 'strike': 'struck', 'swim': 'swam swum', 'take': 'took taken',
    'teach': 'taught', 'tear': 'tore torn', 'tell': 'told', 'think': 'thought', 'throw': 'threw thrown',
    'understand': 'understood', 'wake': 'woke woken', 'wear': 'wore worn', 'win': 'won', 'write': 'wrote written',
    'child': 'children', 'foot': 'feet', 'man': 'men', 'woman': 'women', 'tooth': 'teeth', 'mouse': 'mice',
    'person': 'people', 'leaf': 'leaves', 'knife': 'knives', 'wife': 'wives', 'life': 'lives', 'shelf': 'shelves',
    'good': 'better best', 'bad': 'worse worst', 'many': 'more most', 'much': 'more most', 'little': 'less least',
}


def word_forms(lemma):
    """The lemma and its regular (and common irregular) inflections, lower case."""
    w = lemma.lower()
    forms = {w, w + 's', w + 'es', w + 'ed', w + 'd', w + 'ing', w + 'er', w + 'est', w + 'ly', w + "'s", w + '’s'}
    if w.endswith('e'):
        forms |= {w[:-1] + 'ing', w[:-1] + 'ed'}
    if w.endswith('y'):
        forms |= {w[:-1] + 'ies', w[:-1] + 'ied', w[:-1] + 'ier', w[:-1] + 'iest', w[:-1] + 'ily'}
    if re.search(r'[^aeiou][aeiou][bdgklmnprt]$', w):
        forms |= {w + w[-1] + 'ing', w + w[-1] + 'ed', w + w[-1] + 'er', w + w[-1] + 'est'}
    if w.endswith('ic'):
        forms |= {w + 'ally'}
    if w.endswith('le'):
        forms |= {w[:-1] + 'y'}
    forms |= set(IRREGULAR.get(w, '').split())
    return forms


PLACEHOLDER_FA = 'نمونه‌ای برای کاربرد'


def example_lines(words, report, translations):
    """One line per core word: its example sentence, tokenised on spaces; the word itself (any inflection, or every
    part of a phrasal verb) carries the card's lexemeId so it is bold and blue."""
    lines = []
    for number, card in enumerate(words, 1):
        example = card['example']
        if PLACEHOLDER_FA in example.get('translationFa', ''):
            # A third of the drafts' examples say "an example of X meaning Y" instead of translating the sentence.
            example['translationFa'] = translations[example['text']]
            report['exampleTranslated'] += 1
        assert PLACEHOLDER_FA not in example['translationFa'], example['text']
        parts = card['lemma'].lower().split()
        forms = word_forms(parts[0])
        tokens, marked = [], 0
        for surface in example['text'].split():
            token = {'surface': surface}
            word = bare(surface)
            if word in forms or (len(parts) > 1 and marked and word in parts[1:]):
                token['lexemeId'] = card['lexemeId']
                marked += 1
            tokens.append(token)
        assert marked, (card['lemma'], example['text'])
        lines.append({'id': f'line-{number}', 'text': example['text'], 'translationFa': example['translationFa'],
                      'translationEn': example.get('translationEn', example['text']), 'tokens': tokens})
    return lines


def topic(draft, unit):
    """"4000 Essential English Words — Book 1 — Unit 1: The Amalfi Coast" → "The Amalfi Coast"."""
    match = re.search(rf'Unit {unit}: (.+)$', draft['title'])
    assert match, draft['title']
    return match.group(1).strip()


def main():
    repo = pathlib.Path(sys.argv[1])
    commit = sys.argv[2] if len(sys.argv) > 2 else ''
    book = int(sys.argv[3]) if len(sys.argv) > 3 else 1
    source = repo / f'en/4000-words/Book {book}'
    data = json.loads((repo / f'en/data/book{book}/data.json').read_text('utf-8'))
    out = ASSETS / f'vocab4000/book{book}'
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    glosses = song_glosses()
    glosses.update(json.loads((ROOT / 'scripts/data/4000-extra-glosses.json').read_text('utf-8'))['glosses'])
    rewrite = load_rewrite(ROOT / f'scripts/data/4000-book{book}-rewrite.txt')
    translations = json.loads((ROOT / f'scripts/data/4000-book{book}-examples-fa.json').read_text('utf-8'))['examples']
    # The book's own headwords (any unit) gloss first: dictionary meanings beat the 504/1100 in-context glosses.
    for path in sorted(source.glob('Unit */Unit *.rddraft.json')):
        for card in json.loads(path.read_text('utf-8'))['vocabulary']:
            glosses[card['lemma'].lower()] = card['translationFa']
    index, credits, total, report = [], {}, 0, Report()
    for unit in range(1, UNITS + 1):
        name = f'Unit {unit:02d}'
        draft = json.loads((source / name / f'{name}.rddraft.json').read_text('utf-8'))
        assert draft['draftSchemaVersion'] == 1 and draft['targetLanguage'] == 'en'
        credits = draft.get('credits', credits)
        lesson = base.lesson(unit, draft, WORDS_PER_LESSON)
        song_id = lesson['songId']
        assert song_id == f'en-4000-book{book}-u{unit:02d}', song_id
        lesson.update({'book': book, 'unit': unit, 'topic': topic(draft, unit)})
        repair(lesson, unit, book_parts(data, unit), glosses, report, translations, rewrite)
        path = out / f'{song_id}.json'
        path.write_text(json.dumps(lesson, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
        total += path.stat().st_size
        index.append({
            'number': unit, 'songId': song_id, 'level': lesson['level'], 'storyTitle': lesson['topic'],
            'words': [base.pick(w, 'lexemeId', 'lemma', 'translationFa', 'translationEn') for w in lesson['vocabulary']],
        })
    result = {
        'formatVersion': 1,
        'book': book,
        'source': {'repository': 'khodehydro/reednace-contents-doc', 'path': f'en/4000-words/Book {book}', 'commit': commit},
        'noticeFa': credits.get('noticeFa', ''),
        'noticeEn': credits.get('noticeEn', ''),
        'repairs': dict(sorted(report.items())),
        'lessons': index,
    }
    (out / 'index.json').write_text(json.dumps(result, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
    words = sum(len(l['words']) for l in index)
    print(f'{out.relative_to(ROOT)}: {len(index)} units, {words} words, index {(out / "index.json").stat().st_size / 1e3:.0f} kB, '
          f'units {total / 1e6:.2f} MB; repairs {dict(sorted(report.items()))}')


if __name__ == '__main__':
    main()
