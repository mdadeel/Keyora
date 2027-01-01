"""Builds languages/<code>.txt.gz for the languages in assets/languages.txt, and fills in that file's last three columns.

Usage: python -I tools/build_langs.py <sources dir> <assets dir> <languages dir> [held-out sentences dir]

Run tools/build_next.py afterwards: it adds the third column, the words that usually come next.

The app downloads the lists from the repository at the tag in WordLists.kt and checks their SHA-256. After changing or
adding a list, make a new tag and put it there; never move an old one, or installed versions can't add languages.

A language whose sources aren't there keeps its line and its list. The sources dir holds, for each language:
  w/<code>.txt   github.com/hermitdave/FrequencyWords, content/2018/<code>/<code>_50k.txt, or _full where that is missing
                 (CC BY-SA 4.0). Marathi has none and is counted from the sentences alone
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
                                   "sk:slk sl:slv hr:hrv bs:bos sr:srp ro:ron ca:cat gl:glg eu:eus et:est lv:lvs lt:lit is:isl sq:sqi pt-BR:por pt-PT:por "
                                   "ru:rus uk:ukr hi:hin mr:mar ar:ara ur:urd fa:pes vi:vie ko:kor ta:tam te:tel tl:tgl").split())
LISTS = {"pt-BR": "pt_br", "pt-PT": "pt"}
FOLD = {"ł": "l", "đ": "d", "ø": "o", "æ": "ae", "œ": "oe", "ß": "ss", "ı": "i", "ð": "d", "þ": "th",
        # й and ї have keys of their own; ґ and ъ wait under г and ь. The half space of Persian is often left out
        "й": "й", "ї": "ї", "ґ": "г", "ъ": "ь", "\u200c": "", "\u200d": ""}
# Every other script lists its whole alphabet in languages.txt
OTHER_SCRIPTS = set("ru uk hi mr ar ur fa ko ta te".split())
# Vietnamese has some 7000 syllables; the rest of its list is names and English
LIMITS = {"vi": 9_000}
SAME = {
    "fa": str.maketrans("يكىۀة", "یکیهه"),
    "ur": str.maketrans("يكىهةۀ", "یکیہۃہ"),
}
ARABIC_MARKS = re.compile("[\u064b-\u0652\u0670\u0640]")
LEADS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
VOWELS = "ㅏ ㅐ ㅑ ㅒ ㅓ ㅔ ㅕ ㅖ ㅗ ㅗㅏ ㅗㅐ ㅗㅣ ㅛ ㅜ ㅜㅓ ㅜㅔ ㅜㅣ ㅠ ㅡ ㅡㅣ ㅣ".split()
TAILS = [""] + "ㄱ ㄲ ㄱㅅ ㄴ ㄴㅈ ㄴㅎ ㄷ ㄹ ㄹㄱ ㄹㅁ ㄹㅂ ㄹㅅ ㄹㅌ ㄹㅍ ㄹㅎ ㅁ ㅂ ㅂㅅ ㅅ ㅆ ㅇ ㅈ ㅊ ㅋ ㅌ ㅍ ㅎ".split()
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
    "uk": "бля* хуй* хує* хуя* пізд* єба* їба* курв* сука суки",
    "vi": "địt đụ lồn cặc buồi đĩ",
    "mr": "झवा* झवत* भोसड* रांड* लंड गांड*",
    "ur": "چوت* گانڈ* لنڈ بھوسڑ* رنڈی* مادرچود بہنچود",
    "id ms": "kontol memek ngentot* pukimak puki jembut",
}


def lower(text, code):
    if code == "tr":
        text = text.replace("I", "ı").replace("İ", "i")
    text = unicodedata.normalize("NFC", text.lower().replace("i\u0307", "i").replace("’", "'"))
    if code in ("ar", "fa", "ur"):
        text = ARABIC_MARKS.sub("", text).translate(SAME.get(code, {})).strip("\u200c\u200d")
    if code == "ar":
        # Films often write these verbal nouns with a hamza they don't have
        text = text.replace("إست", "است")
    return text.replace("ş", "ș").replace("ţ", "ț") if code == "ro" else text


def fold_letter(c):
    """Like Letters.fold in Languages.kt: without accents; a Korean syllable is the keys it is typed with."""
    if c in FOLD:
        return FOLD[c]
    if "가" <= c <= "힣":
        n = ord(c) - ord("가")
        return LEADS[n // 588] + VOWELS[n % 588 // 28] + TAILS[n % 28]
    # A vowel sign that is made of two isn't an accent
    return unicodedata.normalize("NFD", c)[0] if c.isalpha() else c


def fold(word):
    return "".join(map(fold_letter, word))


def sentences(path):
    for line in bz2.open(path, "rt", encoding="utf-8"):
        yield line.rstrip("\n").split("\t")[2]


def build(row, src, out_dir, english, held):
    code, letters = row[0], row[5]
    other = code in OTHER_SCRIPTS
    allowed = set(map(chr, range(ord("가"), ord("힣") + 1))) if code == "ko" else set(letters) if other else set("abcdefghijklmnopqrstuvwxyz" + letters)
    if code == "uk":
        allowed.add("'")
        # Ukrainian subtitles are full of Russian
        english = {w: 100 for w in (line.split(" ")[0] for line in open(f"{src}/w/ru.txt", encoding="utf-8")) if w}
    # Vowel signs aren't letters to Python, and split the words
    token = re.compile(r"[\w\u0300-\u036f\u064b-\u0670\u0900-\u0963\u0b80-\u0be3\u0c00-\u0c63\u200c\u200d'’ʼ]+") if other else re.compile(r"[^\W\d_]+")
    count, seen, capital, inside, first = Counter(), Counter(), Counter(), Counter(), Counter()
    films = f"{src}/w/{LISTS.get(code, code)}.txt"
    for line in open(films, encoding="utf-8") if os.path.exists(films) else ():
        word, n = line.rsplit(" ", 1)
        word = lower(word, code).strip("'")
        # Seen once in the small lists, it is as likely a slip as a word
        if word and set(word) <= allowed and int(n) > 1:
            count[word] += int(n)
    kept_out = []
    for i, text in enumerate(sentences(f"{src}/t/{ISO3[code]}.bz2")):
        if i % 10 == 0:
            kept_out.append(text)
            continue
        text = unicodedata.normalize("NFC", text)
        for m in token.finditer(text):
            word = lower(m.group().replace("ʼ", "'"), code).strip("'")
            if not word or not set(word) <= allowed:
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
    if not count:
        count.update({w: n for w, n in seen.items() if n >= 2})
    for word, n in seen.items():
        if n >= 3 and word not in count and (len(word) > 1):
            count[word] = max(1, min(int(n * share), 200))

    # "manana" is only "mañana" without its accent; "esta" and "está" are both words
    twins = {}
    for word in count:
        # Russian is mostly written without ё, and that isn't wrong
        if not word.isascii() and fold(word) != word and code != "ru":
            twins.setdefault(fold(word), []).append(word)
    for plain, accented in twins.items():
        if plain not in count:
            continue
        best = max(accented, key=lambda w: count[w])
        if seen[plain] + seen[best] >= 8:
            # With enough text a real word shows up; one that is only typed carelessly hardly does
            wrong = seen[best] > seen[plain] * (30 if seen[plain] + seen[best] >= 100 and code != "ar" else 4)
        else:
            # Romanian subtitles mostly leave the accents out, and Arabic ones the hamza
            wrong = count[best] > count[plain] * (0.2 if code in ("ro", "ar") else 6)
        if wrong:
            count[best] += count.pop(plain)

    ranked = [(w, n) for w, n in count.most_common() if len(w) > 1 or n > 2000][:LIMITS.get(code, WORDS)]
    top, low = math.log(ranked[0][1]), math.log(ranked[-1][1])
    rude = set()
    rude_file = f"{src}/r/{'fil' if code == 'tl' else code[:2]}.txt"
    if os.path.exists(rude_file):
        rude = {lower(line.strip(), code) for line in open(rude_file, encoding="utf-8")}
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
        foreign = (enough or code == "vi") and not seen[word] and english.get(word, 0) >= 100
        # Ukrainian sentences quote a little Russian too, just far less than films do
        foreign = foreign or code == "uk" and word in english and seen[word] * share < n * 0.05
        if word in rude or foreign:
            value = 0
        out.append((word, written(word), value))
    out.sort(key=lambda x: (fold(x[0]), [ord(c) for c in x[0]]))
    # No timestamp, so the same words always give the same checksum
    data = gzip.compress("\n".join(f"{w}\t{v}" for _, w, v in out).encode(), 9, mtime=0)
    with open(f"{out_dir}/{code}.txt.gz", "wb") as f:
        f.write(data)
    # The example sentences are all about one Tom
    starters = [w for w, _ in first.most_common(20) if len(w) > 1 and written(w) == w and not w.startswith(("tom", "том", "टॉम", "توم", "تام", "ٹام", "톰", "டாம்", "టామ్"))][:6]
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
        jobs = [pool.submit(build, r, src, out_dir, english, held) if os.path.exists(f"{src}/t/{ISO3[r[0]]}.bz2") else "\t".join(r) for r in rows]
        lines = [j if isinstance(j, str) else j.result() for j in jobs]
    with open(f"{assets}/languages.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(comments + lines) + "\n")
