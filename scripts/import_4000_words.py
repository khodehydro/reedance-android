#!/usr/bin/env python3
"""Bundle "4000 Essential English Words" (Book 1) for the English Learn section, like 504 / 1100 Words.

Source: khodehydro/reednace-contents-doc
  en/4000-words/Book N/Unit NN/Unit NN.rddraft.json   30 Studio drafts per book, 20 core words each
  en/data/bookN/data.json                             the book itself: per unit the word list (part of speech,
                                                      definition, example) and the reading text (the unit's story)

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
  * Story: the drafts' template ("The Word Wall — Unit N") is replaced by the book's own reading text, split into
    sentences and pages; the words the book links carry their card's lexemeId (bold and blue);
  * definitions and examples: the book's own (the drafts' were long and flowery);
  * Lines: each word's example sentence (the word used in a sentence, bold and blue), not a definition;
  * translations: every example, story line and story title has a hand-made Persian translation in
    scripts/data/4000-book{N}-fa.txt (and -examples-fa.json); a missing one stops the import and is listed;
  * Persian meanings that named another part of speech are fixed by scripts/data/4000-book{N}-rewrite.txt;
  * word tokens: the drafts repeat the English surface as its "Persian" gloss (and core words carry the whole line's
    translation); core words get their card meaning, other words a gloss from the bundled 504/1100 lessons or none.

Book 2 on have no Studio drafts: each unit is built from en/data/bookN/data.json alone, with hand-made Persian
meanings, IPA and Persian readings in scripts/data/4000-bookN-meanings.txt.

Usage: python3 scripts/import_4000_words.py /path/to/reednace-contents-doc [commit] [book]
"""
import collections
import glob
import hashlib
import html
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
    'aux. v.': ('verb', 'فعل کمکی'), 'aux.': ('verb', 'فعل کمکی'),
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


ITEM = re.compile(r'<li img="[^"]*" pro="[^"]*" word="([^"]*)"><div><em>([^<]*)</em>(.*?)</div><div>(.*?)</div></li>', re.S)
VOCA = re.compile(r'<a class="voca" href="#" tabindex="(\d+)"><strong>(.*?)</strong></a>', re.S)
MARK = re.compile(r'⟦(\d+)\|([^⟧]*)⟧')
SPEECH = re.compile(r'^[A-Z][\w’\']*(?: [A-Z][\w’\']*)?(?: [a-z]+)? (?:said|asked|shouted|replied|thought|cried|answered|'
                    r'yelled|whispered|added|claimed|explained|announced|called|continued|responded|suggested|admitted|'
                    r'warned|promised|exclaimed|laughed|screamed|told \w+)\b[^"“”]*[.!?]$')
ABBR = re.compile(r'\b(?:Mr|Mrs|Ms|Dr|St|Mt|Jr|Sr|a\.m|p\.m|U\.S|etc|vs)\.$')
MISSING = []


def text_of(fragment):
    return re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', '', fragment)).replace('\xa0', ' ')).strip()


def book_items(reading):
    """The unit's word list: (word, part of speech, definition, (example, {forms in <strong>})) in the book's order."""
    out = []
    for word, part, definition, example in ITEM.findall(reading):
        strong = {bare(w) for s in re.findall(r'<strong>(.*?)</strong>', example, re.S) for w in text_of(s).split()}
        out.append((word.strip(), part.strip(), text_of(definition), (text_of(example), strong)))
    return out


def book_parts(data, unit):
    """Headwords of one unit in the book's order with their part of speech (`<em>v.</em>`)."""
    return [(word, part) for word, part, _, _ in book_items(data['flashcard'][unit - 1]['reading'])]


def translate(translations, text):
    if text not in translations:
        MISSING.append(text)
        return PLACEHOLDER_FA
    return translations[text]


def split_sentences(paragraph):
    parts = re.split(r'(?:(?<=[.!?])|(?<=[.!?]["”’]))\s+(?=["“‘A-Z0-9⟦])', paragraph)
    out = []
    for part in (p.strip() for p in parts if p.strip()):
        # «"Let's go." Liz said.» stays one line; so does «Mr. Smith».
        if out and (SPEECH.match(MARK.sub(r'\2', part)) and re.search(r'[.!?]["”]$', out[-1]) or ABBR.search(MARK.sub(r'\2', out[-1]))):
            out[-1] += ' ' + part
        else:
            out.append(part)
    return out


def book_story(reading, words, translations):
    """The reading text after the word list: title, paragraphs → lines; the words the book links (`class="voca"`,
    `tabindex` = 0-based word number) carry their card's lexemeId, other forms of the unit's words too."""
    sub = reading[reading.find('<h3'):]

    def plain(fragment):
        fragment = VOCA.sub(lambda m: ' '.join(f'⟦{m.group(1)}|{w}⟧' for w in text_of(m.group(2)).split()), fragment)
        # «…for you."The spider agreed.» / «…answer?""False!"»: the book drops the space between sentences.
        return re.sub(r'([.!?][”"])(?=[“"A-Z])', r'\1 ', text_of(fragment))

    title = plain(re.search(r'<h3>(.*?)</h3>', sub, re.S).group(1))
    # Footnotes ("* hooves - the feet of animals like deer and horses") are dropped with their marks ("hooves*").
    texts = [re.sub(r'(?<=\S)\*', '', plain(x)) for x in re.findall(r'<p>(.*?)</p>', sub, re.S)]
    paragraphs = [split_sentences(p) for p in texts if p and not p.startswith('*')]
    # Pages of 4–10 lines that end with a paragraph (the dialogues have many one-line paragraphs); a longer paragraph
    # is cut into even pieces.
    pages, page = [], []
    for paragraph in paragraphs:
        if len(page) >= 4 and len(page) + len(paragraph) > 10:
            pages.append(page)
            page = []
        pieces = -(-len(paragraph) // 10)
        size = -(-len(paragraph) // pieces)
        for start in range(0, len(paragraph), size):
            page += paragraph[start:start + size]
            if len(page) >= 4 and start + size < len(paragraph):
                pages.append(page)
                page = []
        if len(page) >= 4:
            pages.append(page)
            page = []
    if page:
        (pages[-1].extend(page) if pages and len(page) < 3 else pages.append(page))
    # A short page followed by a long paragraph can still run past 10 lines: such a page is cut into even pieces.
    def even(page):
        size = -(-len(page) // -(-len(page) // 10))
        return [page[i:i + size] for i in range(0, len(page), size)]
    pages = [piece for page in pages for piece in even(page)]
    linked = {int(n) for page in pages for line in page for n, _ in MARK.findall(line)}
    out = []
    for p, page in enumerate(pages, 1):
        lines = []
        for n, raw in enumerate(page, 1):
            tokens = []
            for surface in raw.split():
                hit = MARK.fullmatch(re.sub(r'^([^⟦]*)⟦', r'⟦', re.sub(r'⟧([^⟧]*)$', r'⟧', surface)) or '')
                plain_surface = MARK.sub(r'\2', surface)
                token = {'surface': plain_surface}
                if hit:
                    card = words[int(hit.group(1))]
                    # A few links carry another word's number («minerals» → miner, «rent» → accomplish): the word whose
                    # forms match wins; irregular forms («dug», «overcame») keep the book's link.
                    word = bare(plain_surface)
                    if ' ' not in card['lemma'] and word not in word_forms(card['lemma'].lower()):
                        card = next((c for c in words if ' ' not in c['lemma'] and word in word_forms(c['lemma'].lower())), card)
                    parts = card['lemma'].lower().split()
                    if len(parts) == 1 or bare(plain_surface) in parts:
                        token['lexemeId'] = card['lexemeId']
                else:
                    word = bare(plain_surface)
                    for i, card in enumerate(words):
                        if i not in linked and ' ' not in card['lemma'] and word in word_forms(card['lemma'].lower()):
                            token['lexemeId'] = card['lexemeId']
                            break
                tokens.append(token)
            text = MARK.sub(r'\2', raw)
            lines.append({'id': f'story-{p}-{n}', 'text': text, 'translationFa': translate(translations, text), 'tokens': tokens})
        out.append(lines)
    return {'title': MARK.sub(r'\2', title), 'titleFa': translate(translations, MARK.sub(r'\2', title)), 'pages': out}


def pick_distractors(words, target, seed, count=2):
    others = [w for w in words if w['lexemeId'] != target['lexemeId']]
    ranked = sorted(others, key=lambda w: hashlib.sha256(f'{seed}|{w["lexemeId"]}'.encode()).hexdigest())
    return ranked[:count]


class Report(collections.Counter):
    pass


def repair(lesson, unit, reading, glosses, report, translations, rewrite, names=None):
    parts = [(word, part) for word, part, _, _ in book_items(reading)]
    words = lesson['vocabulary']
    by_id = {w['lexemeId']: w for w in words}
    by_lemma = {w['lemma'].lower(): w for w in words}
    # Part of speech.
    assert [p[0].lower() for p in parts] == [w['lemma'].lower() for w in words], (unit, parts)
    for word, (_, part) in zip(words, parts):
        en, fa = PARTS[PART_FIXES.get((lesson.get('book'), word['lemma']), part)]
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
    # The book's own definition and example sentence for every word (the drafts' were long and flowery).
    for card, (_, _, definition, example) in zip(words, book_items(reading)):
        for q in lesson['questions']:
            for option in q['options']:
                if card.get('translationEn') and option.get('en') == card['translationEn']:
                    option['en'] = definition
            if card.get('translationEn'):
                for key in ('promptEn', 'explanationEn'):
                    q[key] = q[key].replace(card['translationEn'], definition)
        card['translationEn'] = definition
        report['definitionBook'] += 1
        text, strong = example
        if card['example']['text'] != text:
            card['example'] = {'text': text, 'translationFa': translate(translations, text), 'translationEn': text}
            report['exampleBook'] += 1
        card['_strong'] = strong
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
    # Story: the book's reading text (en/data/bookN/data.json) replaces the drafts' template ("Sara read “X” aloud …").
    lesson['story'] = book_story(reading, words, translations)
    report['storyLineBook'] += sum(len(page) for page in lesson['story']['pages'])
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
    lesson['sentences'] = [x for x in lesson['sentences'] if x['kind'] != 'sentence' or not x['text'].startswith('The word “')]
    for item in lesson['sentences']:
        if item['kind'] == 'idiom':
            item.pop('lineId', None)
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
            word = word.replace('’', "'")
            if re.fullmatch(r'[$\d.,:°-]+(?:-\w+)?', word) and not re.search(r'[a-z]{3}', word):
                token.pop('translationFa', None)  # "7", "$10.25", "1966": nothing to look up
                continue
            cased = token['surface'].strip().strip(EDGE).replace('’', "'")
            gloss = (names or {}).get(re.sub(r"'s$", '', cased)) or TEMPLATE_GLOSSES.get(word) or glosses.get(word)
            for stem in (re.sub(r"'s?$", '', word), word.split('—')[0], word.split('-')[-1]):
                if gloss is None and stem != word:
                    gloss = glosses.get(stem)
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


def load_rewrite(path):
    """Hand-written fixes, one unit after `@ N`:
      f | lemma | Persian meaning (the drafts' named another part of speech or carried English phrases)
      u | unit topic (a typo in the drafts' title)"""
    units, unit = {}, None
    for raw in (path.read_text('utf-8') if path.exists() else '').splitlines():
        line = raw.strip()
        if not line or line.startswith('#'):
            continue
        if line.startswith('@'):
            unit = units.setdefault(int(line[1:]), {})
            continue
        tag, *fields = [f.strip() for f in line.split('|')]
        if tag == 'f':
            unit.setdefault('fa', {})[fields[0]] = fields[1]
        elif tag == 'u':
            unit['topic'] = fields[0]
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
            example['translationFa'] = translate(translations, example['text'])
            report['exampleTranslated'] += 1
        assert PLACEHOLDER_FA not in example['translationFa'] or MISSING, example['text']
        parts = card['lemma'].lower().split()
        forms = word_forms(parts[0])
        tokens, marked = [], 0
        for surface in example['text'].split():
            token = {'surface': surface}
            word = bare(surface)
            if word in forms or word in card.get('_strong', ()) or ('-' in word and any(piece in forms for piece in word.split('-'))) or (len(parts) > 1 and marked and word in parts[1:]):
                token['lexemeId'] = card['lexemeId']
                marked += 1
            tokens.append(token)
        assert marked, (card['lemma'], example['text'])
        card.pop('_strong', None)
        lines.append({'id': f'line-{number}', 'text': example['text'], 'translationFa': example['translationFa'],
                      'translationEn': example.get('translationEn', example['text']), 'tokens': tokens})
    return lines


def topic(draft, unit):
    """"4000 Essential English Words — Book 1 — Unit 1: The Amalfi Coast" → "The Amalfi Coast"."""
    match = re.search(rf'Unit {unit}: (.+)$', draft['title'])
    assert match, draft['title']
    return match.group(1).strip()


def load_meanings(path):
    """Books without Studio drafts (Book 2 on): `@ N` then `lemma | Persian meaning | IPA | Persian reading` per word."""
    units, unit = {}, None
    for raw in path.read_text('utf-8').splitlines():
        line = raw.strip()
        if not line or line.startswith('#'):
            continue
        if line.startswith('@ '):
            unit = units.setdefault(int(line[2:]), {})
            continue
        lemma, fa, ipa, reading = [x.strip() for x in line.split(' | ')]
        assert PERSIAN.search(fa) and PERSIAN.search(reading) and ipa.startswith('/') and ipa.endswith('/'), line
        unit[lemma.lower()] = (fa, ipa, reading)
    return units


def lesson_from_book(book, unit, flashcard, meanings, translations, level):
    """A unit built from the book alone, shaped like base.lesson() of a Studio draft so repair() treats both alike:
    the 20 cards (hand-made Persian meaning, IPA and reading; the book's part of speech, definition and example) and
    ten "Word meaning" questions (words 1–10; repair() adds the match, typing and order questions)."""
    topic_en = re.sub(r'^Unit \d+:\s*', '', text_of(flashcard['en']))
    song_id = f'en-4000-book{book}-u{unit:02d}'
    cards = []
    for word, part, definition, (example, _) in book_items(flashcard['reading']):
        fa, ipa, reading = meanings[unit][word.lower()]
        part_en, part_fa = PARTS[PART_FIXES.get((book, word), part)]
        cards.append({'lexemeId': 'en:' + word.lower().replace(' ', '-'), 'lemma': word, 'translationFa': fa,
                      'translationEn': definition, 'ipa': ipa, 'faReading': reading, 'partFa': part_fa, 'partEn': part_en,
                      'example': {'text': example, 'translationFa': translate(translations, example), 'translationEn': example}})
    assert len(cards) == WORDS_PER_LESSON and len(meanings[unit]) == WORDS_PER_LESSON, (unit, len(cards))
    assert len({c['translationFa'] for c in cards}) == WORDS_PER_LESSON, unit
    questions = []
    for number, card in enumerate(cards[:10], 1):
        seed = f'{song_id}|q-{number}'
        choices = [card] + pick_distractors(cards, card, seed)
        slot = int(hashlib.sha256(seed.encode()).hexdigest(), 16) % len(choices)
        choices.insert(slot, choices.pop(0))
        questions.append({
            'id': f'q-{number}', 'type': 'choice', 'skillFa': 'معنی واژه', 'skillEn': 'Word meaning',
            'promptFa': f'معنی «{card["lemma"]}» کدام است؟', 'promptEn': f'What does “{card["lemma"]}” mean?',
            'options': [{'id': f'o-{i + 1}', 'fa': w['translationFa'], 'en': w['translationEn']} for i, w in enumerate(choices)],
            'correctId': f'o-{slot + 1}',
            'explanationFa': f'«{card["lemma"]}» به معنی «{card["translationFa"]}» است.',
            'explanationEn': f'“{card["lemma"]}” means: {card["translationEn"]}',
            'relatedLexemeIds': [card['lexemeId']],
        })
    return {
        'number': unit, 'songId': song_id,
        'title': f'4000 Essential English Words — Book {book} — Unit {unit}: {topic_en}',
        'level': level, 'locale': 'en-US', 'targetLanguage': 'en', 'lyrics': [], 'vocabulary': cards, 'glossary': [],
        'sentences': [], 'questions': questions, 'story': {'title': topic_en, 'pages': []},
        'book': book, 'unit': unit, 'topic': topic_en,
    }


# Slips in the book data (en/data/bookN/data.json): typos, closing quotes it dropped, a garbled definition and a
# definition that is an example sentence. Each `old` must occur exactly once in the unit's reading HTML.
SOURCE_FIXES = {2: {
    2: [('<strong>consist </strong>of certain is to be made of parts or things them.',
         '<strong>consist </strong>of certain parts or things is to be made of them.')],
    3: [('"We must fight,” the Spartan', '“We must fight,” the Spartan')],
    8: [('"Well, you win, Ricky said.', '"Well, you win," Ricky said.')],
    13: [('I will <strong>guarantee </strong>that the loan will be repaid.',
          'To <strong>guarantee </strong>something is to promise that it will happen.')],
    25: [('How Comet Got His Taill', 'How Comet Got His Tail'),
         (', the rock replied. “But', ',” the rock replied. “But'),
         ('"Come a little closer, the star said', '"Come a little closer," the star said')],
    29: [('I will give it to him or her, Set said.', 'I will give it to him or her," Set said.')],
    30: [('"Now you are cought!"', '"Now you are caught!"')],
}, 3: {
    2: [(' be there. /div&gt;<div>Kevin', ' be there.</div><div>Kevin'), ('a long discussion.</div></div></li>', 'a long discussion.</div></li>')],
    18: [('<strong>Thunder </strong></a><a', '<strong>Thunder</strong></a> <a')],
    19: [('"Just give her a pear, she said.', '"Just give her a pear," she said.')],
    26: [('I said." That\'s not true!"', 'I said. "That\'s not true!"')],
    29: [('your grandmother, the grandfather said.', 'your grandmother," the grandfather said.')],
}, 4: {
    9: [('himself, “Those idiots', 'himself, "Those idiots')],
    13: [('the blind, she said. “Over', 'the blind," she said. "Over'), ('please?” he asked', 'please?" he asked')],
    17: [('so much, the landlord said', 'so much," the landlord said')],
}, 5: {
    4: [('of well- known songs', 'of well-known songs')],
    5: [('test!” he replied.', 'test!" he replied.')],
    7: [('should be built,” he said."', 'should be built," he said.'), ('ever made.”', 'ever made."')],
    8: [('check your bag.”', 'check your bag."'), ('good student."', 'good student.”'), ('the “on" <a', 'the “on” <a'),
        ('</a>, they said. "We bought', '</a>," they said. "We bought')],
    12: [('He said, “May I try?"', 'He said, "May I try?"')],
    13: [('special breakfast.”', 'special breakfast."'), ('“The race is about to start, said', '"The race is about to start," said')],
    16: [('“Hi, I\'m Stephanie.', '"Hi, I\'m Stephanie.')],
    17: [('dangerous and cruel- people', 'dangerous and cruel; people')],
    18: [('“I can\'t today.', '"I can\'t today.')],
    19: [('It calmed me,” Rachel', 'It calmed me," Rachel')],
    22: [('made the bed very b.</div>', 'made the bed very <strong>cozy</strong>.</div>')],
    25: [('“It isn\'t', '"It isn\'t')],
    27: [('<em>n.</em> he <strong>equator', '<em>n.</em> The <strong>equator'), ('word="Oxygen"', 'word="oxygen"')],
    30: [('brought us together.”', 'brought us together."')],
}, 6: {
    5: [('After leat, I release', 'After I eat, I release')],
    16: [('the tour goes better than this!"', 'the tour goes better than this!”')],
    17: [('Will you please help me?</p>', 'Will you please help me?"</p>')],
    22: [('"What was that?” he wondered', '“What was that?” he wondered')],
    24: [('"You should give up, his friends told him.', '"You should give up," his friends told him.')],
    25: [('go in the morning.” But', 'go in the morning." But')],
    27: [('"Never be afraid to be vocal, the editor later wrote.', '"Never be afraid to be vocal," the editor later wrote.')],
    29: [('live with the change"', 'live with the change."')],
}}

# Slips in the book data's part of speech ("also" an adjective, "write" a noun — their definitions say otherwise).
PART_FIXES = {(2, 'also'): 'adv.', (2, 'write'): 'v.', (3, 'inhabit'): 'v.', (3, 'host'): 'n.',
              (4, 'integral'): 'adj.', (4, 'latter'): 'adj.', (4, 'quantum'): 'adj.',
              (6, 'relevant'): 'adj.'}
BOOK_NOTICE = {
    'noticeFa': 'فهرست سرواژه‌ها، تعریف‌ها، جمله‌های مثال و داستان هر واحد از خود کتاب 4000 واژهٔ ضروری انگلیسی، جلد {n} است؛ '
                'معنی و تلفظ فارسی، ترجمه‌ها و تمرین‌ها برای ریدنس آماده شده‌اند.',
    'noticeEn': 'Headwords, definitions, example sentences and each unit\'s story come from 4000 Essential English Words '
                'Book {n}. Persian meanings and readings, translations and practice are prepared for Reedance.',
}
# Capitalised names (and proper nouns) of a book that the lower-case glosses read as common words ("Bill" ≠ bill).
NAME_GLOSSES = {6: {'Bill': 'بیل (نام خاص)', 'Mark': 'مارک (نام خاص)', 'Dean': 'دین (نام خاص)', 'Frank': 'فرانک (نام خاص)',
                    'Rich': 'ریچ (نام خاص)', 'Turkey': 'عثمانی (ترکیه)', 'US': 'آمریکا', 'Pole': 'قطب',
                    'Majesty': 'علیاحضرت', 'Marbles': 'تندیس‌ها (تندیس‌های الگین)'}}
# Book 2 on: the units' level (Book 1 takes it from the drafts).
BOOK_LEVEL = {2: 'A2', 3: 'B1', 4: 'B1', 5: 'B2', 6: 'B2'}


def load_pairs(path):
    """`English sentence | Persian translation` per line: the book's examples, story lines and story titles."""
    pairs = {}
    if path.exists():
        for raw in path.read_text('utf-8').splitlines():
            if raw.strip() and not raw.startswith(('#', '@ ')):
                en, fa = raw.rsplit(' | ', 1)
                pairs[en.strip()] = fa.strip()
    return pairs


def main():
    repo = pathlib.Path(sys.argv[1])
    commit = sys.argv[2] if len(sys.argv) > 2 else ''
    book = int(sys.argv[3]) if len(sys.argv) > 3 else 1
    source = repo / f'en/4000-words/Book {book}'
    data = json.loads((repo / f'en/data/book{book}/data.json').read_text('utf-8'))
    for unit, fixes in SOURCE_FIXES.get(book, {}).items():
        card = data['flashcard'][unit - 1]
        for old, new in fixes:
            assert card['reading'].count(old) == 1, (unit, old)
            card['reading'] = card['reading'].replace(old, new)
    out = ASSETS / f'vocab4000/book{book}'
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    glosses = song_glosses()
    glosses.update(json.loads((ROOT / 'scripts/data/4000-extra-glosses.json').read_text('utf-8'))['glosses'])
    rewrite = load_rewrite(ROOT / f'scripts/data/4000-book{book}-rewrite.txt')
    examples = ROOT / f'scripts/data/4000-book{book}-examples-fa.json'
    translations = json.loads(examples.read_text('utf-8'))['examples'] if examples.exists() else {}
    translations.update(load_pairs(ROOT / f'scripts/data/4000-book{book}-fa.txt'))
    # Book 1 comes from Studio drafts; later books from the book data alone, with hand-made meanings.
    drafted = source.exists()
    meanings = None if drafted else load_meanings(ROOT / f'scripts/data/4000-book{book}-meanings.txt')
    # The book's own headwords (any unit) gloss first: dictionary meanings beat the 504/1100 in-context glosses.
    for path in sorted(source.glob('Unit */Unit *.rddraft.json')):
        for card in json.loads(path.read_text('utf-8'))['vocabulary']:
            glosses[card['lemma'].lower()] = card['translationFa']
    for words in (meanings or {}).values():
        glosses.update({lemma: fa for lemma, (fa, _, _) in words.items()})
    index, credits, total, report = [], {}, 0, Report()
    for unit in range(1, UNITS + 1):
        MISSING.append(f'@ {unit}')
        if drafted:
            name = f'Unit {unit:02d}'
            draft = json.loads((source / name / f'{name}.rddraft.json').read_text('utf-8'))
            assert draft['draftSchemaVersion'] == 1 and draft['targetLanguage'] == 'en'
            credits = draft.get('credits', credits)
            lesson = base.lesson(unit, draft, WORDS_PER_LESSON)
            lesson.update({'book': book, 'unit': unit, 'topic': topic(draft, unit)})
        else:
            credits = {k: v.format(n=book) for k, v in BOOK_NOTICE.items()}
            lesson = lesson_from_book(book, unit, data['flashcard'][unit - 1], meanings, translations, BOOK_LEVEL[book])
        song_id = lesson['songId']
        assert song_id == f'en-4000-book{book}-u{unit:02d}', song_id
        repair(lesson, unit, data['flashcard'][unit - 1]['reading'], glosses, report, translations, rewrite,
               NAME_GLOSSES.get(book))
        path = out / f'{song_id}.json'
        path.write_text(json.dumps(lesson, ensure_ascii=False, separators=(',', ':')) + '\n', 'utf-8')
        total += path.stat().st_size
        index.append({
            'number': unit, 'songId': song_id, 'level': lesson['level'], 'storyTitle': lesson['story']['title'],
            'words': [base.pick(w, 'lexemeId', 'lemma', 'translationFa', 'translationEn') for w in lesson['vocabulary']],
        })
    missing = [m for i, m in enumerate(MISSING) if not (m.startswith('@ ') and (i + 1 == len(MISSING) or MISSING[i + 1].startswith('@ ')))]
    if missing:
        pathlib.Path('/tmp/4000-missing-fa.txt').write_text('\n'.join(dict.fromkeys(missing)) + '\n', 'utf-8')
        sys.exit(f'{sum(not m.startswith("@") for m in missing)} sentences need a Persian translation: /tmp/4000-missing-fa.txt')
    result = {
        'formatVersion': 1,
        'book': book,
        'source': {'repository': 'khodehydro/reednace-contents-doc',
                   'path': f'en/4000-words/Book {book}' if drafted else f'en/data/book{book}', 'commit': commit},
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
