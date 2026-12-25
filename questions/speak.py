"""Writes things out the way they're said, for Quid's voice: "Henry VIII" is "Henry the eighth" and "WALL·E" is "Wally".

If a name comes out wrong, spell it in SAY the way it sounds.
"""
import re

SAY = {"LEGO": "Lego", "IKEA": "Ikea", "TARDIS": "Tardis", 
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
        t = re.sub(r"(symbol|formula) (?!for\b|of\b|is\b)([A-Za-z0-9]+)", lambda m: m[1] + " " + " ".join(re.findall(r"\d+|[A-Za-z]", m[2])).upper(), t)
    t = re.sub(KINGS + r" ([IVX]+)\b(?!\.)", lambda m: f"{m[1]} the {NTH[roman(m[2]) - 1]}" if roman(m[2]) <= 20 else m[0], t)
    t = re.sub(r"\b([IVX]{2,}|(?<=Part )[IVX]|(?<=War )[IVX]|(?<=Episode )[IVX])\b", lambda m: CARD[roman(m[0]) - 1] if 0 < roman(m[0]) <= 20 else m[0], t)
    t = re.sub(r"\bNo\. ?(\d)", r"number \1", t)
    t = re.sub(r"\bvs?\. ", "versus ", t)
    t = re.sub(r"\b(\d+)p\b", r"\1 pence", t)
    t = re.sub(r"^-(\d)", r"minus \1", t)
    t = t.replace("&", "and").replace("4′33″", "four minutes thirty-three").replace("°C", " degrees").replace("°", " degrees")
    t = re.sub(r"\s*[\[(](.*?)[\])]", r", \1,", t)
    t = re.sub(r"[“”\"*_~^|]", "", t).replace("...", "").replace("…", "").replace("/", " ")
    t = re.sub(r"(\d)\s*[-–]\s*(\d)", r"\1 to \2", t)
    return re.sub(r"\s+([?.!,])", r"\1", re.sub(r"\s+", " ", re.sub(r",\s*([?.,])", r"\1", t))).strip()
