#!/usr/bin/env python3
"""Builds the pack of questions that goes inside the app.

    python3 questions/build.py <folder with OpenTriviaQA> <folder for the pack>

written.txt    written for Quid
facts-*.txt    tables of facts, each of which makes a question
made.tsv       made from open data, and only kept if Wikipedia backs them up. README.md here says how
checked.tsv    the ones from OpenTriviaQA that were read and kept, some of them reworded
levels.tsv     how hard the first, second and fourth of those are

Each line of the pack is: id, category, kind, level, question, right answer, three wrong answers. An id never
changes when a question from OpenTriviaQA is reworded, so phones still know who has seen it.
"""
import collections
import glob
import hashlib
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CATEGORIES = "geo his sci nat art mus scr spo foo gen".split()

plain = lambda s: re.sub(r"[^a-z0-9]+", " ", s.lower()).strip()
sha = lambda s: hashlib.sha1(s.encode()).hexdigest()[:10]
problems = []


def lines(name):
    with open(os.path.join(HERE, name), encoding="utf-8") as f:
        return [l.rstrip("\n") for l in f if l.strip() and not l.startswith("#")]


# --- OpenTriviaQA -------------------------------------------------------------------------------------------

SOURCE = {
    "geography": "geo", "world": "geo", "history": "his", "people": "his", "science-technology": "sci",
    "animals": "nat", "humanities": "art", "literature": "art", "music": "mus", "movies": "scr",
    "television": "scr", "entertainment": "scr", "sports": "spo", "hobbies": "gen", "general": "gen",
    "for-kids": "gen", "religion-faith": "gen",
}
FOOD = re.compile(r"\b(dish|cheese|soup|cocktail|cake|drink|beverage|wine|coffee|cuisine|bread|noodles|rice|ice cream|kitchen|fruit|vegetable|cooked|dessert|foods?)\b", re.I)


def trivia(folder):
    for path in sorted(glob.glob(os.path.join(folder, "categories", "*"))):
        with open(path, encoding="utf-8", errors="replace") as f:
            text = f.read().replace("\r", "")
        for block in re.split(r"(?m)^#Q ", text)[1:]:
            m = re.search(r"(?m)^\^ ?(.*)$", block)
            if not m:
                continue
            q, a = " ".join(block[: m.start()].split()), " ".join(m.group(1).split())
            options = [" ".join(o.split()) for o in re.findall(r"(?m)^[A-Z] (.*)$", block[m.end():])]
            yield q, a, options


# --- Our own ------------------------------------------------------------------------------------------------

def tables():
    for path in sorted(glob.glob(os.path.join(HERE, "facts-*.txt"))):
        category = question = None
        for line in lines(os.path.basename(path)):
            if line.startswith("@"):
                category, question = line[1:4], line[5:]
                continue
            pairs = [p.split("=", 1) for p in re.split(r"; ", line)]
            if any(len(p) != 2 for p in pairs):
                problems.append(f"not a pair in: {line[:60]}")
                continue
            answers = sorted({a for _, a in pairs})
            for thing, answer in pairs:
                key = sha(question.rstrip("*") + "|" + thing)
                text = question.rstrip("*").replace("{}", thing).replace(",?", "?")
                text = re.sub(r"\b([Aa]) (?=[aeiouAEIO])", r"\1n ", text)
                if question.endswith("*"):
                    wrong = years(int(answer), key)
                else:
                    overlap = lambda o: plain(o) in plain(answer) or plain(answer) in plain(o)
                    others = [o for o in answers if not overlap(o)]
                    wrong = sorted(others, key=lambda o: sha(key + o))[:3]
                yield key, category, sha(question)[:4], text, answer, wrong


def years(right, key):
    """Three believable years, never later than any that the tables ask about."""
    step = 1 if right > 1900 else 2 if right > 1700 else 5
    near = [right + d * step for d in range(-9, 10) if d and right + d * step <= 2018]
    return [str(y) for y in sorted(sorted(near, key=lambda y: sha(f"{key}{y}"))[:3])]


# --- Tidying ------------------------------------------------------------------------------------------------

BRITISH = {"color": "colour", "colors": "colours", "colored": "coloured", "favorite": "favourite", "gray": "grey",
           "theater": "theatre", "center": "centre", "meters": "metres", "kilometers": "kilometres", "mollusk": "mollusc",
           "harbor": "harbour", "honor": "honour", "neighbor": "neighbour", "flavor": "flavour", "aluminum": "aluminium",
           "colorful": "colourful", "movie": "film", "movies": "films", "soccer": "football", "jewelry": "jewellery", "behavior": "behaviour", "czar": "tsar",
           "odor": "odour", "vapor": "vapour", "maneuverable": "manoeuvrable"}


def tidy(s):
    s = re.sub(r"\b[a-z]+\b", lambda m: BRITISH.get(m.group(), m.group()), " ".join(s.split()))
    s = re.sub(r"\b(the|of|a) \1\b", r"\1", s).replace("Czar", "Tsar")
    return re.sub(r"\s+\?", "?", s).replace("'", "’").replace(' "', " “").replace('"', "”").replace("(“", "(“")


def option(s):
    s = tidy(s).rstrip(".") if not re.search(r"\b[A-Z]\.$|Jr\.$|R\.E\.M\.$", s) else tidy(s)
    return s[0].upper() + s[1:] if len(s) > 1 and s[:2] not in ("c’", "k.") else s


def main(folder, out):
    rows, seen = [], set()

    for key, category, kind, q, a, wrong in tables():
        rows.append((key, category, kind, None, q, a, wrong))
    for line in lines("written.txt"):
        category, q, a, wrong = line.split("|")
        rows.append((sha(q), category, "-", None, q, a, wrong.split(" / ")))

    listed = {r[0]: r for r in (l.split("\t") for l in lines("checked.tsv"))}
    for q, a, options in trivia(folder):
        key = sha(plain(q) + "|" + plain(a))
        if key in seen or key not in listed:
            continue
        seen.add(key)
        row = listed[key]
        category = row[1]
        wrong = [o for o in options if o != a]
        if len(row) > 2:
            q = row[2]
        if len(row) > 3:
            a, wrong = row[3], row[4:]
        if FOOD.search(q) and category in ("gen", "geo", "spo"):
            category = "foo"
        rows.append((key, category, "-", None, q, a, wrong))
    for key in set(listed) - seen:
        problems.append(f"listed in checked.tsv but not in OpenTriviaQA: {key}")

    for line in lines("made.tsv"):
        key, category, kind, level, q, a, *wrong = line.split("\t")
        rows.append((key, category, kind, level, q, a, wrong))

    levels = dict(l.split("\t") for l in lines("levels.tsv"))
    words = lambda q: frozenset(w for w in plain(q).split() if len(w) > 3)
    by_answer = collections.defaultdict(list)
    kept, ids, texts = [], set(), set()
    for key, category, kind, level, q, a, wrong in rows:
        q, a, wrong = tidy(q), option(a), [option(w) for w in wrong]
        alike = [o for o in by_answer[plain(a)] if len(words(q) & o) / max(1, len(words(q) | o)) >= 0.6]
        if alike and kind == "-":
            print("same as another, left out:", q)
            continue
        by_answer[plain(a)].append(words(q))
        level = level or levels.get(key)
        if level not in ("1", "2", "3"):
            problems.append(f"no level: {key} {q}")
            continue
        if category not in CATEGORIES or len(wrong) != 3 or len({plain(o) or o for o in [a, *wrong]}) != 4:
            problems.append(f"bad options: {q} {a} {wrong}")
        # Some patterns ask the same thing about different options, such as which of four countries has no coast.
        if key in ids or (q.lower(), a.lower()) in texts:
            problems.append(f"twice: {q} {a}")
        if "\t" in q or not q.endswith("?") or max(map(len, [a, *wrong])) > 48 or len(q) > 125:
            problems.append(f"bad text: {q} {a} {wrong}")
        ids.add(key)
        texts.add((q.lower(), a.lower()))
        kept.append((key, category, kind, level, q, a, *wrong))
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "questions.tsv"), "w", encoding="utf-8") as f:
        f.write("\n".join(sorted("\t".join(k) for k in kept)) + "\n")
    count = lambda i: dict(sorted(collections.Counter(k[i] for k in kept).items()))
    print(f"questions: {len(kept)}", count(1), "levels:", count(3))
    if problems:
        sys.exit("\n".join(problems))


main(*sys.argv[1:3])
