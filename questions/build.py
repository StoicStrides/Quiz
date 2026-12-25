#!/usr/bin/env python3
"""Builds the pack of questions that goes inside the app.

    python3 questions/build.py <folder with OpenTriviaQA> <folder for the pack>

written.txt    written for Quid
facts-*.txt    tables of facts, each of which makes a question
made.tsv       made from open data, and only kept if Wikipedia backs them up. README.md here says how
checked.tsv    the ones from OpenTriviaQA that were read and kept, some of them reworded
levels.tsv     how hard the first, second and fourth of those are
sets.tsv       things to put in order and to pair up, made from the facts above
spoken.tsv.gz  how everything is said out loud, made by speak.py

Each line of questions.tsv is: id, category, kind, level, question, right answer, three wrong answers, the other ways
it can be asked (f for true or false, t for typing it, y for a slider), and other real answers that are spelt so nearly
the same that a typed answer mustn't be taken for them. An id never
changes when a question from OpenTriviaQA is reworded, so phones still know who has seen it.
"""
import collections
import gzip
import glob
import hashlib
import os
import re
import shutil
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


# These have one answer that you could think of for yourself.
TYPED = re.compile(r"^(Who (wrote|painted|composed|directed|played|discovered|succeeded|was (Prime|the first))|Which (author created|act released|star was born|British sitcom|element has|planet|tree produces|UK city|car maker|football club|county|river|country (did|won|does the car|does)|war included|royal house|spirit|language)|What is the (capital|currency|highest|birthstone)|What (do Americans|is a (baby|female|male)|was .* formerly|are people from|do we call someone)|In (which country|which sport|Greek|Roman)|Where were the Summer|How many (strings|players)|From which language|Who is or was|Which sport is)")


def ways(kind, level, q, a):
    """For the tables. The ones in made.tsv say for themselves, and the one-offs often need their options."""
    if "Which of these" in q:
        return ""
    if a.isdigit() and re.match(r"In which year", q):
        return "fy"
    return "ft" if kind != "-" and level != "3" and TYPED.match(q) and len(a) <= 28 and "(" not in a else "f"


def letters(s):
    return re.sub(r"^the ", "", plain(s.lower())).replace(" ", "")


def distance(a, b, most):
    if abs(len(a) - len(b)) > most:
        return most + 1
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        last, row[0] = row[0], i
        for j, y in enumerate(b, 1):
            last, row[j] = row[j], min(row[j] + 1, row[j - 1] + 1, last + (x != y))
        if min(row) > most:
            return most + 1
    return row[-1]


def texts_to_say(kept, sets):
    """Everything that Quid reads aloud. Flags can't be, and nor can pairs."""
    out = set()
    for k in kept:
        if ord(k[4][0]) < 0x1F000:
            out |= {k[4], *k[5:9]}
    for line in sets:
        p = line.split("\t")
        if p[5] == "o":
            out |= {p[4], *p[6].split("|")}
    return out


def main(folder, out):
    rows, seen = [], set()

    for key, category, kind, q, a, wrong in tables():
        rows.append((key, category, kind, None, q, a, wrong, None))
    for line in lines("written.txt"):
        category, q, a, wrong = line.split("|")
        rows.append((sha(q), category, "-", None, q, a, wrong.split(" / "), None))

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
        rows.append((key, category, "-", None, q, a, wrong, None))
    for key in set(listed) - seen:
        problems.append(f"listed in checked.tsv but not in OpenTriviaQA: {key}")

    for line in lines("made.tsv"):
        key, category, kind, level, q, a, *wrong, way = line.split("\t")
        rows.append((key, category, kind, level, q, a, wrong, way.strip("-")))

    levels = dict(l.split("\t") for l in lines("levels.tsv"))
    words = lambda q: frozenset(w for w in plain(q).split() if len(w) > 3)
    by_answer = collections.defaultdict(list)
    kept, ids, texts = [], set(), set()
    for key, category, kind, level, q, a, wrong, way in rows:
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
        kept.append((key, category, kind, level, q, a, *wrong, (ways(kind, level, q, a) if way is None else way) or "-"))
    # Real answers that a typed one might be mistaken for: nearly the same letters, or somebody else with that surname.
    others = collections.defaultdict(set)
    for k in kept:
        others[k[1]] |= {k[5]}
    near = {}
    for k in kept:
        if "t" in k[9] and k[5] not in near and not k[5].isdigit():
            a, last = letters(k[5]), plain(k[5]).split()[-1:]
            # As much as Match.kt lets through.
            slack = 0 if len(a) <= 3 else 1 if len(a) <= 6 else 2 if len(a) <= 10 else 3 if len(a) <= 16 else 4
            family = k[1] in ("art", "mus", "scr", "his", "sci") and " " in k[5] and last[0] not in ("jr", "band", "boys", "games", "studios", "war")
            near[k[5]] = sorted(
                o for o in others[k[1]] if o != k[5] and letters(o) != a and not o.isdigit()
                and (slack and distance(letters(o), a, slack) <= slack or family and " " in o and plain(o).split()[-1:] == last)
            )[:12]
    kept = [(*k, "|".join(near.get(k[5], [])) if "t" in k[9] else "") for k in kept]
    sets = []
    for line in lines("sets.tsv"):
        key, category, kind, level, text, form, items, matches = line.split("\t")
        those = [[tidy(x) for x in side.split("|")] if side else [] for side in (items, matches)]
        if key in ids or form not in ("o", "p") or len(set(those[0])) != 4 or form == "p" and len(set(those[1])) != 4:
            problems.append(f"bad set: {line}")
        ids.add(key)
        sets.append("\t".join([key, category, kind, level, tidy(text), form, *("|".join(side) for side in those)]))
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "sets.tsv"), "w", encoding="utf-8") as f:
        f.write("\n".join(sorted(sets)) + "\n")
    say = os.path.join(HERE, "spoken.tsv.gz")
    if os.path.exists(say):
        with gzip.open(say, "rb") as f, open(os.path.join(out, "spoken.tsv"), "wb") as to:
            shutil.copyfileobj(f, to)
        with gzip.open(say, "rt", encoding="utf-8") as f:
            said = {l.split("\t")[0] for l in f}
        silent = sorted(texts_to_say(kept, sets) - said)
        # Quid only leaves these out when it's reading aloud.
        print(f"can't be read aloud until speak.py has been run: {len(silent)}", silent[:5] if silent else "")
    with open(os.path.join(out, "questions.tsv"), "w", encoding="utf-8") as f:
        f.write("\n".join(sorted("\t".join(k) for k in kept)) + "\n")
    count = lambda i: dict(sorted(collections.Counter(k[i] for k in kept).items()))
    print(f"questions: {len(kept) + len(sets)}", count(1), "levels:", count(3), "sets:", len(sets))
    print("can be typed:", sum("t" in k[9] for k in kept), "true or false:", sum("f" in k[9] for k in kept), "slider:", sum("y" in k[9] for k in kept))
    if problems:
        sys.exit("\n".join(problems))


if __name__ == "__main__":
    main(*sys.argv[1:3])
