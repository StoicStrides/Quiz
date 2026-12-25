#!/usr/bin/env python3
"""Builds the two question packs that go inside the app.

    python3 questions/build.py <folder with OpenTriviaQA> <folder for the packs>

checked.tsv  questions somebody has read: written.txt, the facts-*.txt tables, and the ones from
             OpenTriviaQA that are listed in checked.tsv here
extra.tsv    more from OpenTriviaQA, only filtered by the rules below

Each line is: id, category, kind, question, right answer, three wrong answers. An id never changes when a
question from OpenTriviaQA is reworded, so phones still know who has seen it.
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
DATED = re.compile(r"\b(current|currently|latest|recent|recently|today|now|as of|so far|to date|this year|still|newest|last|average|approximately|most|record|ever|only|largest|fastest|biggest|tallest|highest|longest)\b|\b20[0-3]\d\b", re.I)
NEEDS_CONTEXT = re.compile(r"\b(of|among) (these|the following|the above|those)\b|\bthe following\b|\b(these|not|except|this|never|you|your)\b", re.I)
ALL_OF = re.compile(r"\b(all|none|both|neither|any) of\b|\ball the above\b|^(none|all|both|neither)\b", re.I)
AMERICAN = re.compile(r"\b(U\.?S\.?A?|Americas?|Americans?|NFL|NBA|MLB|NHL|NCAA|NASCAR|Super Bowl|World Series|baseball|football|quarterback|sitcom|soap|reality|Survivor|Idol|states?|presidents?|senator|congress|supreme court|episode|season|county|college|university|WWE|wrestl\w+|Nickelodeon|anime|amendment|governor)\b", re.I)
SENSITIVE = re.compile(r"\b(suicide|suicidal|sex\w*|rape\w*|drugs?|marijuana|cannabis|cocaine|heroin|nazis?|hitler|holocaust|jew\w*|muslims?|gay|murder\w*|kill\w*|porn\w*|condoms?|hiv|aids|genital\w*|penis|vagina\w*|racis\w*|slaves?|scientolog\w*|terror\w*|abortion)\b", re.I)
LOST = re.compile(r"\b(dont|doesnt|didnt|isnt|wasnt|arent|werent|cant|couldnt|wouldnt|wont|hasnt|hadnt|whats|thats|theres|theyre|youre|countrys|citys|bodys|earths|englands|britains|womans|natures|peoples|childrens|womens|mens|todays)\b", re.I)


def trivia(folder):
    for path in sorted(glob.glob(os.path.join(folder, "categories", "*"))):
        name = os.path.basename(path)
        with open(path, encoding="utf-8", errors="replace") as f:
            text = f.read().replace("\r", "")
        for block in re.split(r"(?m)^#Q ", text)[1:]:
            m = re.search(r"(?m)^\^ ?(.*)$", block)
            if not m:
                continue
            q, a = " ".join(block[: m.start()].split()), " ".join(m.group(1).split())
            options = [" ".join(o.split()) for o in re.findall(r"(?m)^[A-Z] (.*)$", block[m.end():])]
            yield name, q, a, options


def clean_enough(q, a, options):
    wrong = [o for o in options if o != a]
    return (
        len(options) == 4 and len(wrong) == 3 and len({plain(o) for o in options}) == 4
        and q.endswith("?") and 25 <= len(q) <= 105 and "\ufffd" not in q + "".join(options)
        and "_" not in q and "..." not in q and q.count('"') % 2 == 0
        and len(a.split()) <= 4 and max(map(len, options)) <= 32 and plain(a) not in plain(q)
        and not any(ALL_OF.search(o) for o in options)
        and not any(r.search(q) for r in (DATED, NEEDS_CONTEXT, AMERICAN, SENSITIVE, LOST))
        and not AMERICAN.search(a) and not any(SENSITIVE.search(o) for o in options)
    )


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
           "colorful": "colourful", "movie": "film", "movies": "films", "soccer": "football", "jewelry": "jewellery", "behavior": "behaviour", "czar": "tsar"}


def tidy(s):
    s = re.sub(r"\b[a-z]+\b", lambda m: BRITISH.get(m.group(), m.group()), " ".join(s.split()))
    s = re.sub(r"\b(the|of|a) \1\b", r"\1", s).replace("Czar", "Tsar")
    return re.sub(r"\s+\?", "?", s).replace("'", "’").replace(' "', " “").replace('"', "”").replace("(“", "(“")


def option(s):
    s = tidy(s).rstrip(".") if not re.search(r"\b[A-Z]\.$|Jr\.$|R\.E\.M\.$", s) else tidy(s)
    return s[0].upper() + s[1:] if len(s) > 1 and s[:2] not in ("c’", "k.") else s


def main(folder, out):
    checked, extra, seen = [], [], set()

    for key, category, kind, q, a, wrong in tables():
        checked.append((key, category, kind, q, a, wrong))
    for line in lines("written.txt"):
        category, q, a, wrong = line.split("|")
        checked.append((sha(q), category, "-", q, a, wrong.split(" / ")))

    listed = {r[0]: r for r in (l.split("\t") for l in lines("checked.tsv"))}
    rejected = set(lines("rejected.txt"))
    for source, q, a, options in trivia(folder):
        key = sha(plain(q) + "|" + plain(a))
        if key in seen or key in rejected:
            continue
        category = SOURCE.get(source)
        if key in listed:
            row = listed[key]
            category = row[1]
            wrong = [o for o in options if o != a]
            if len(row) > 2:
                q = row[2]
            if len(row) > 3:
                a, wrong = row[3], row[4:]
            target = checked
        elif category and clean_enough(q, a, options):
            wrong, target = [o for o in options if o != a], extra
        else:
            continue
        seen.add(key)
        if FOOD.search(q) and category in ("gen", "geo", "spo"):
            category = "foo"
        target.append((key, category, "-", q, a, wrong))
    for key in set(listed) - seen:
        problems.append(f"listed in checked.tsv but not in OpenTriviaQA: {key}")

    words = lambda q: frozenset(w for w in plain(q).split() if len(w) > 3)
    by_answer = collections.defaultdict(list)
    os.makedirs(out, exist_ok=True)
    for name, rows in (("checked", checked), ("extra", extra)):
        kept, ids, texts = [], set(), set()
        for key, category, kind, q, a, wrong in rows:
            q, a, wrong = tidy(q), option(a), [option(w) for w in wrong]
            alike = [o for o in by_answer[plain(a)] if len(words(q) & o) / max(1, len(words(q) | o)) >= 0.6]
            if alike and kind == "-":
                if name == "checked":
                    print("same as another, left out:", q)
                continue
            if name == "extra" and len({plain(o) for o in [a, *wrong]}) != 4:
                continue
            by_answer[plain(a)].append(words(q))
            if category not in CATEGORIES or len(wrong) != 3 or len({plain(o) or o for o in [a, *wrong]}) != 4:
                problems.append(f"bad options: {q} {a} {wrong}")
            if key in ids or q.lower() in texts:
                problems.append(f"twice: {q}")
            if "\t" in q or not q.endswith("?") or max(map(len, [a, *wrong])) > 48 or len(q) > 125:
                problems.append(f"bad text: {q} {a} {wrong}")
            ids.add(key)
            texts.add(q.lower())
            kept.append("\t".join([key, category, kind, q, a, *wrong]))
        with open(os.path.join(out, name + ".tsv"), "w", encoding="utf-8") as f:
            f.write("\n".join(sorted(kept)) + "\n")
        count = collections.Counter(k.split("\t")[1] for k in kept)
        print(f"{name}: {len(kept)}", dict(count.most_common()))
    if problems:
        sys.exit("\n".join(problems))


main(*sys.argv[1:3])
