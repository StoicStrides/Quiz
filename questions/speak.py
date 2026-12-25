#!/usr/bin/env python3
"""Works out how everything that Quid reads aloud is said, in British English, and keeps it in spoken.tsv.gz.

    pip install --no-deps misaki && pip install spacy num2words espeakng-loader phonemizer-fork addict regex
    pip install https://github.com/explosion/spacy-models/releases/download/en_core_web_sm-3.8.0/en_core_web_sm-3.8.0-py3-none-any.whl
    python3 questions/speak.py app/src/main/assets        (after build.py)

Only what's new since last time is worked out. Doing it here means that the app needs no pronouncing dictionary, and
that a name it gets wrong can be put right in SAY below.
"""
import gzip
import os
import re
import sys
import unicodedata

import build

HERE = os.path.dirname(os.path.abspath(__file__))
FILE = os.path.join(HERE, "spoken.tsv.gz")

# What Quid says between the questions.
PHRASES = [
    "One.", "Two.", "Three.", "Four.", "True or false?", "Is that true or false?", "Which year?", "Say the numbers in order.",
    "That’s right.", "Yes, that’s it.", "Correct.", "That’s spot on.", "You got it.", "No, it’s", "Not this time. It’s", "It was", "Time’s up. It was", "Passed. It was",
    "It was true.", "It was false.", "The right order was", "Did you say", "Is that your answer?", "Stop the game?", "Sorry, I didn’t catch that.", "Say it again?", "Next question.",
    "Here’s the first question.", "Last question.", "You got", "out of", "You got every one of them!", "Say again to play another, or stop.", "Goodbye.", "Your score is", "so far.",
    "Near enough. It was", "Hello. This is how I sound.",
    "Is it", "Was it", "What’s the right order?", "Nice one, that’s right.", "Well done, that’s it.", "Exactly right.", "Not quite. It’s", "Afraid not. It’s", "Good guess, but it’s",
]
PHRASES += [str(n) + "." for n in range(0, 61)] + [str(n) for n in range(1066, 2027)]

# Names that need a hand, as they'd be written if English were spelt sensibly.
SAY = {
    "WALL·E": "Wally", "Siân": "Sharn", "Saoirse": "Seersha", "Björk": "Byurk", "Beyoncé": "Beeyonsay", "Sade": "Sharday", "Hermione": "Hermyonee",
    "Nguyễn": "Nwen", "Goethe": "Gerta", "Van Gogh": "Van Goff", "van Gogh": "van Goff", "Milngavie": "Mulguy", "Cholmondeley": "Chumley", "Rihanna": "Reearna",
    "INXS": "in excess", "AC/DC": "A C D C", "R.E.M.": "R E M", "U2": "You Two", "UB40": "You B Forty", "a-ha": "ah hah", "A-ha": "ah hah", "BTS": "B T S", "ABBA": "Abba", "OMD": "O M D",
    "Se7en": "Seven", "M*A*S*H": "Mash", "[REC]": "Rec", "Kanye": "Kahnyay", "Ke$ha": "Kesha", "P!nk": "Pink", "will.i.am": "will I am", "deadmau5": "dead mouse", "JAY-Z": "Jay Zee", "Jay-Z": "Jay Zee",
    "Pho": "Fuh", "pho": "fuh", "Hi-de-Hi!": "High dee high", "Yosemite": "Yossemity", "Versailles": "Vair sigh", "Louvre": "Loover", "Wensum": "Wensum", "Uffizi": "Ooffeetsy",
}
KINGS = r"(Henry|Edward|George|William|Richard|James|Charles|Elizabeth|Mary|Louis|Philip|Nicholas|Alexander|Catherine|Frederick|Ivan|Peter|Pius|Paul|John|Napoleon|Ramesses|Ferdinand|Francis|Victor Emmanuel|Christian|Haakon|Gustav|Leopold|Otto|Umberto|Wilhelm|Malcolm|Robert|David|Ptolemy|Selim|Mehmed|Darius|Joseph|Maximilian|Urban|Innocent|Gregory|Benedict|Clement|Leo|Julius|Sixtus|Boniface)"
NTH = "first second third fourth fifth sixth seventh eighth ninth tenth eleventh twelfth thirteenth fourteenth fifteenth sixteenth seventeenth eighteenth nineteenth twentieth".split()
CARD = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty".split()


def roman(s):
    v = {"I": 1, "V": 5, "X": 10, "L": 50, "C": 100, "D": 500, "M": 1000}
    return sum(-v[a] if v[a] < v.get(b, 0) else v[a] for a, b in zip(s, s[1:] + " "))


def easier(t):
    """[t] as it would be written out in full."""
    for a, b in SAY.items():
        t = re.sub(r"(?<!\w)" + re.escape(a) + r"(?!\w)", b, t)
    t = re.sub(r"ending \.(\w+)", lambda m: "ending dot " + " ".join(m[1].upper()), t)
    if "Roman numerals" in t:
        t = re.sub(r"\b[IVXLCDM]{2,}\b", lambda m: " ".join(m[0]), t)
    t = t.translate(str.maketrans("₀₁₂₃₄₅₆₇₈₉", "0123456789")) if re.search("[₀-₉]", t) else t
    if "chemical" in t or "formula" in t:
        t = re.sub(r"(symbol|formula) ([A-Za-z0-9]+)", lambda m: m[1] + " " + " ".join(re.findall(r"\d+|[A-Za-z]", m[2])), t)
    t = re.sub(KINGS + r" ([IVX]+)\b(?!\.)", lambda m: f"{m[1]} the {NTH[roman(m[2]) - 1]}" if roman(m[2]) <= 20 else m[0], t)
    t = re.sub(r"\b([IVX]{2,}|(?<=Part )[IVX]|(?<=War )[IVX]|(?<=Episode )[IVX])\b", lambda m: CARD[roman(m[0]) - 1] if 0 < roman(m[0]) <= 20 else m[0], t)
    t = re.sub(r"\bNo\. ?(\d)", r"number \1", t)
    t = re.sub(r"\bvs?\. ", "versus ", t)
    t = re.sub(r"^-(\d)", r"minus \1", t)
    t = t.replace("&", "and").replace("4′33″", "four minutes thirty-three").replace("°", " degrees")
    t = re.sub(r"\s*[\[(](.*?)[\])]", r", \1,", t)
    t = re.sub(r"[“”\"*_~^|]", "", t).replace("...", "").replace("…", "").replace("/", " ")
    t = re.sub(r"(\d)\s*[-–]\s*(\d)", r"\1 to \2", t)
    return re.sub(r"\s+([?.!,])", r"\1", re.sub(r"\s+", " ", re.sub(r",\s*([?.,])", r"\1", t))).strip()


def bare(t):
    return "".join(c for c in unicodedata.normalize("NFKD", t.replace("ø", "o").replace("đ", "d").replace("ł", "l").replace("ð", "th").replace("þ", "th").replace("ə", "a")) if not unicodedata.combining(c))


def everything(folder):
    kept = [l.rstrip("\n").split("\t") for l in open(os.path.join(folder, "questions.tsv"), encoding="utf-8")]
    sets = [l.rstrip("\n") for l in open(os.path.join(folder, "sets.tsv"), encoding="utf-8")]
    return build.texts_to_say(kept, sets) | set(PHRASES)


def main(folder):
    import espeakng_loader
    from phonemizer.backend.espeak.wrapper import EspeakWrapper
    EspeakWrapper.set_library(espeakng_loader.get_library_path())
    os.environ["ESPEAK_DATA_PATH"] = espeakng_loader.get_data_path()
    from misaki import en, espeak
    british = en.G2P(trf=False, british=True, fallback=espeak.EspeakFallback(british=True), unk="")

    said = {}
    if os.path.exists(FILE):
        with gzip.open(FILE, "rt", encoding="utf-8") as f:
            said = dict(l.rstrip("\n").split("\t") for l in f)
    wanted = everything(folder)
    new = sorted(wanted - said.keys())
    for i, text in enumerate(new):
        sounds = british(easier(text))[0]
        # Letters that it doesn't know get spelt out one by one, which is no way to say a name.
        if "lˌɛt" in sounds or "sˈɪmbəl" in sounds or not re.search(r"\w", sounds):
            sounds = british(easier(bare(text)))[0]
        said[text] = re.sub(r"\s+", " ", sounds).strip()
        if i % 5000 == 0:
            print(i, "of", len(new), flush=True)
    keep = {t: s for t, s in said.items() if t in wanted}
    silent = [t for t, s in keep.items() if not s]
    print(f"{len(new)} new, {len(keep)} in all, {len(silent)} with nothing to say", silent[:10])
    with gzip.GzipFile(FILE, "wb", mtime=0) as f:
        f.write("".join(f"{t}\t{s}\n" for t, s in sorted(keep.items()) if s).encode())


if __name__ == "__main__":
    main(sys.argv[1])
