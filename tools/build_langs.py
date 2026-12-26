"""Builds languages/<code>.txt.gz for the languages in assets/languages.txt, and fills in that file's last three columns.

Usage: python -I tools/build_langs.py <sources dir> <assets dir> <languages dir> [held-out sentences dir]

The app downloads the lists from the repository at the tag in WordLists.kt and checks their SHA-256. After changing a
list, make a new tag ("words-2") and put it there; never move an old one, or installed versions can't add languages.

The sources dir holds, for each language:
  w/<code>.txt   github.com/hermitdave/FrequencyWords, content/2018/<code>/<code>_50k.txt (CC BY-SA 4.0)
  t/<iso3>.bz2   tatoeba.org exports, per_language/<iso3>/<iso3>_sentences.tsv.bz2 (CC BY 2.0 FR)
  r/<code>.txt   github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words, where it has one (CC BY 4.0)

<code>.txt.gz  "word<TAB>frequency", sorted by lowercase word without its accents; frequency 0 is a real word that is never suggested
starters       words that often begin a sentence, in languages.txt

Every tenth sentence is left out, and written to the last argument if given, to test the result on text it hasn't seen.
"""
import bz2
import gzip
import hashlib
import math
import os
import re
import sys
import unicodedata
from collections import Counter

WORDS = 50_000
ISO3 = dict(p.split(":") for p in ("es:spa fr:fra de:deu it:ita nl:nld tr:tur id:ind ms:zsm pl:pol sv:swe da:dan no:nob fi:fin hu:hun cs:ces "
                                   "sk:slk sl:slv hr:hrv bs:bos sr:srp ro:ron ca:cat gl:glg eu:eus et:est lv:lvs lt:lit is:isl sq:sqi pt-BR:por pt-PT:por").split())
LISTS = {"pt-BR": "pt_br", "pt-PT": "pt"}
FOLD = {"ł": "l", "đ": "d", "ø": "o", "æ": "ae", "œ": "oe", "ß": "ss", "ı": "i", "ð": "d", "þ": "th"}
# German nouns take a capital; these endings make nouns
GERMAN_NOUN = re.compile(r".{3,}(ung|ungen|heit|heiten|keit|keiten|schaft|schaften|tion|tionen|tät|ismus|chen|ling|nis)$")
# For languages without a rude-word file; "x*" is every word starting with x
RUDE = {
    "hr bs sr": "jeb* zajeb* kurv* kurac kurca kurcu kurč* pizd* pičk* picka picku peder*",
    "sl": "jeb* zajeb* kurb* kurac kurca kurc* pizd* pička peder*",
    "sk": "jeb* zajeb* dojeb* kurv* skurv* kokot* pič* pizd* peder* zmrd*",
    "ro": "muie futut* fute futu pula pulă pizda pizdă curva curvă curve curvele",
    "ca": "merda puta putes follar folla cony collons polla cabró cabrons",
    "gl": "merda puta putas foder* carallo cona polla cabrón cabróns",
    "et": "perse persse perses vittu vitt munn munni lits litsid türa",
    "lv": "pist pisties dirst dirsa dirsā mauka maukas",
    "lt": "blyn blet nachui šikna šiknos kekšė kekšės pyzda",
    "is": "fokking fokk tussa tussan ríða hóra",
    "sq": "qif* byth* pidh* kar kari kurvë kurva",
    "id ms": "kontol memek ngentot* pukimak puki jembut",
}


def lower(text, code):
    if code == "tr":
        text = text.replace("I", "ı").replace("İ", "i")
    text = unicodedata.normalize("NFC", text.lower().replace("i\u0307", "i").replace("’", "'"))
    return text.replace("ş", "ș").replace("ţ", "ț") if code == "ro" else text


def fold(word):
    return "".join(FOLD.get(c) or unicodedata.normalize("NFD", c)[0] for c in word)


def sentences(path):
    for line in bz2.open(path, "rt", encoding="utf-8"):
        yield line.rstrip("\n").split("\t")[2]


def build(row, src, out_dir, english, held):
    code, letters = row[0], row[5]
    token = re.compile(r"[^\W\d_]+")
    allowed = set("abcdefghijklmnopqrstuvwxyz" + letters)
    count, seen, capital, inside, first = Counter(), Counter(), Counter(), Counter(), Counter()
    for line in open(f"{src}/w/{LISTS.get(code, code)}.txt", encoding="utf-8"):
        word, n = line.rsplit(" ", 1)
        word = lower(word, code).strip("'")
        if word and set(word) <= allowed:
            count[word] += int(n)
    kept_out = []
    for i, text in enumerate(sentences(f"{src}/t/{ISO3[code]}.bz2")):
        if i % 10 == 0:
            kept_out.append(text)
            continue
        text = unicodedata.normalize("NFC", text)
        for m in token.finditer(text):
            word = lower(m.group(), code)
            if not set(word) <= allowed:
                continue
            seen[word] += 1
            before = text[:m.start()].rstrip()
            if not before:
                first[word] += 1
            elif before[-1] in ",;" or before[-1].isalpha():
                inside[word] += 1
                capital[word] += m.group()[0] != word[0] and not (len(word) > 1 and m.group().isupper())
    if held:
        with open(f"{held}/{code}.txt", "w", encoding="utf-8") as f:
            f.write("\n".join(kept_out[:: max(1, len(kept_out) // 3000)]))
    enough = sum(seen.values()) > 200_000
    # Written text also has words that films lack
    share = sum(count.values()) / max(1, sum(seen.values()))
    for word, n in seen.items():
        if n >= 3 and word not in count and (len(word) > 1):
            count[word] = max(1, min(int(n * share), 200))

    # "manana" is only "mañana" without its accent; "esta" and "está" are both words
    twins = {}
    for word in count:
        if not word.isascii():
            twins.setdefault(fold(word), []).append(word)
    for plain, accented in twins.items():
        if plain not in count:
            continue
        best = max(accented, key=lambda w: count[w])
        if seen[plain] + seen[best] >= 8:
            # With enough text a real word shows up; one that is only typed carelessly hardly does
            wrong = seen[best] > seen[plain] * (30 if seen[plain] + seen[best] >= 100 else 4)
        else:
            # Romanian subtitles mostly leave the accents out
            wrong = count[best] > count[plain] * (0.2 if code == "ro" else 6)
        if wrong:
            count[best] += count.pop(plain)

    ranked = [(w, n) for w, n in count.most_common() if len(w) > 1 or n > 2000][:WORDS]
    top, low = math.log(ranked[0][1]), math.log(ranked[-1][1])
    rude = set()
    if os.path.exists(f"{src}/r/{code[:2]}.txt"):
        rude = {lower(line.strip(), code) for line in open(f"{src}/r/{code[:2]}.txt", encoding="utf-8")}
    for codes, stems in RUDE.items():
        if code in codes.split():
            rude |= {w for w, _ in ranked for r in stems.split() if w == r or (r[-1] == "*" and w.startswith(r[:-1]))}
    nouns = {w for w, _ in ranked if len(w) >= 4 and inside[w] >= 2 and capital[w] > inside[w] * 0.7} if code == "de" else set()

    def written(word):
        if inside[word] >= 2:
            up = capital[word] > inside[word] * 0.7
        elif code == "de":
            # A compound takes the case of its last part
            up = bool(GERMAN_NOUN.match(word)) or any(word[i:] in nouns for i in range(3, len(word) - 3))
        else:
            up = inside[word] == 1 and capital[word] == 1
        if not up:
            return word
        return ("İ" if code == "tr" and word[0] == "i" else word[0].upper()) + word[1:]

    out = []
    for word, n in ranked:
        value = round(50 + 190 * (math.log(n) - low) / (top - low))
        # English left in the subtitles: fine to type, not to offer
        foreign = enough and not seen[word] and english.get(word, 0) >= 100
        if word in rude or foreign:
            value = 0
        out.append((word, written(word), value))
    out.sort(key=lambda x: (fold(x[0]), [ord(c) for c in x[0]]))
    # No timestamp, so the same words always give the same checksum
    data = gzip.compress("\n".join(f"{w}\t{v}" for _, w, v in out).encode(), 9, mtime=0)
    with open(f"{out_dir}/{code}.txt.gz", "wb") as f:
        f.write(data)
    # The example sentences are all about one Tom
    starters = [w for w, _ in first.most_common(20) if len(w) > 1 and written(w) == w and not w.startswith("tom")][:6]
    sys.stdout.reconfigure(encoding="utf-8")
    print(code, len(out), "capitals", sum(w != l for l, w, _ in out), "sentences", len(kept_out) * 10, starters)
    return "\t".join(row[:6] + [" ".join(('İ' if code == 'tr' and w[0] == 'i' else w[0].upper()) + w[1:] for w in starters), str(len(data)), hashlib.sha256(data).hexdigest()])


if __name__ == "__main__":
    src, assets, out_dir = sys.argv[1:4]
    held = sys.argv[4] if len(sys.argv) > 4 else None
    english = {p[0].lower(): int(p[1]) for p in (line.split("\t") for line in open(f"{assets}/words.txt", encoding="utf-8"))}
    from concurrent.futures import ProcessPoolExecutor
    lines = open(f"{assets}/languages.txt", encoding="utf-8").read().splitlines()
    comments = [line for line in lines if line.startswith("#")]
    rows = [line.split("\t") for line in lines if line and not line.startswith("#")]
    with ProcessPoolExecutor(6) as pool:
        jobs = [pool.submit(build, r, src, out_dir, english, held) for r in rows]
        lines = [j.result() for j in jobs]
    with open(f"{assets}/languages.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(comments + lines) + "\n")
