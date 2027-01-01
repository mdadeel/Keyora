"""Adds which words usually follow each word: the third column of languages/<code>.txt.gz, and assets/next.txt for English, Bangla and Banglish.

Usage: python -I tools/build_next.py <sources dir> <assets dir> <languages dir> [code ...]

Run it after build_langs.py or build_words.py; it leaves words and frequencies as they are, and fills in the size and SHA-256 in
languages.txt. The sources dir holds, for each language:
  t/<iso3>.bz2   tatoeba.org exports, per_language/<iso3>/<iso3>_sentences.tsv.bz2 (CC BY 2.0 FR)
  s/<code>.gz    opus.nlpl.eu, OpenSubtitles v2024 mono (from opensubtitles.org); the first 25 MB are plenty, and it may end anywhere

Every tenth sentence of Tatoeba is left out, to test the result on text it hasn't seen.
"""
import gzip
import hashlib
import os
import re
import sys
import zlib
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from build_langs import ISO3, OTHER_SCRIPTS, lower, sentences  # noqa: E402
from build_words import norm  # noqa: E402

ENOUGH = 20  # times a word must be seen before its next words are trusted
KEPT = 10  # the strip shows the first six; the rest help to finish a word
LINES = 1_500_000
ISO = {**ISO3, "en": "eng", "bn": "ben"}
SUBTITLES = {"pt-BR": "pt_BR", "pt-PT": "pt"}
# The example sentences are all about them
PEOPLE = set("tom tom's tomem tomovi tomowi tomin tomia tomilla tomille tomilta tomik tomot tomnak toms tomun tomi tomu tomas tomás mary marie maria maría john том тома тому томом мэри мери توم ماري تام مری ٹام টম মেরি টমের टॉम टॉमने मेरी मैरी 톰은 톰이 톰 톰을 톰의 톰에게 톰과 톰도 톰한테 메리 메리는 메리가 டாம் టామ్".split())
# Words and the signs inside them; anything else ends the phrase
WORD = re.compile(r"[\w\u0300-\u036f\u064b-\u0670\u0900-\u0963\u0981-\u09cd\u09d7\u0b80-\u0be3\u0c00-\u0c63\u200c\u200d'’ʼ-]+")


def subtitles(path):
    """Lines of a gzip file that may be cut off."""
    unzip, rest = zlib.decompressobj(31), b""
    n = 0
    with open(path, "rb") as f:
        while block := f.read(1 << 20):
            lines = (rest + unzip.decompress(block)).split(b"\n")
            rest = lines.pop()
            for line in lines:
                yield line.decode("utf-8", "ignore")
                n += 1
                if n >= LINES:
                    return


def followers(code, src, known):
    """For each word in [known], how often each other one came right after it: in Tatoeba, and in films."""
    def read(lines):
        count = defaultdict(Counter)
        for text in lines:
            text = (norm(text) if code == "bn" else text).replace("’", "'").replace("ʼ", "'")
            last, end = None, 0
            for m in WORD.finditer(text):
                word = lower(m.group(), code).strip("'-")
                if word not in known or word in PEOPLE:
                    last = None
                    continue
                # Only a space between them: pairs never cross punctuation
                if last and text[end:m.start()].isspace():
                    count[last][word] += 1
                last, end = word, m.end()
        return count

    tatoeba, films = f"{src}/t/{ISO[code]}.bz2", f"{src}/s/{SUBTITLES.get(code, code)}.gz"
    return (read((text for i, text in enumerate(sentences(tatoeba)) if i % 10) if os.path.exists(tatoeba) else ()),
            read(subtitles(films) if os.path.exists(films) else ()))


def table(code, src, known, show):
    """word -> its next words, for the words seen often enough to tell."""
    out = {}
    written, spoken = followers(code, src, known)
    size = {id(c): sum(sum(after.values()) for after in c.values()) for c in (written, spoken)}
    # Half as heavy as the films, however many sentences there are, did best on text of both kinds
    weight = min(20, max(0.1, size[id(spoken)] / 2 / max(1, size[id(written)])))
    for word in written.keys() | spoken.keys():
        here, films = written.get(word, {}), spoken.get(word, {})
        seen = Counter(films)
        seen.update(here)
        score = {w: films.get(w, 0) + weight * here.get(w, 0) for w, n in seen.items() if w in show and (n >= 3 or n == 2 and weight > 1 and w in here)}
        good = [show[w] for w in sorted(score, key=lambda w: (-score[w], w))[:KEPT]]
        if good and sum(seen.values()) >= ENOUGH:
            out[word] = good
    return out


def build_list(row, src, out_dir):
    code = row[0]
    path = f"{out_dir}/{code}.txt.gz"
    lines = [line.split("\t")[:2] for line in gzip.open(path, "rt", encoding="utf-8").read().split("\n")]
    known = {lower(w, code) for w, _ in lines}
    show = {lower(w, code): w for w, n in lines if int(n) >= 50}
    nexts = table(code, src, known, show)
    text = "\n".join(f"{w}\t{n}" + (f"\t{' '.join(nexts[k])}" if (k := lower(w, code)) in nexts else "") for w, n in lines)
    data = gzip.compress(text.encode(), 9, mtime=0)
    with open(path, "wb") as f:
        f.write(data)
    print(code, len(nexts), "words with next words,", row[7], "->", len(data), "bytes", flush=True)
    return "\t".join(row[:7] + [str(len(data)), hashlib.sha256(data).hexdigest()])


def build_builtin(src, assets):
    def read(name):
        return [line.split("\t") for line in open(f"{assets}/{name}.txt", encoding="utf-8").read().split("\n") if line and line[0] != "#"]
    english = {w.lower(): (w, int(n)) for w, n in read("words")}
    by_hand = {p[0]: int(p[1]) for p in read("banglish") if len(p) > 1 and p[1].isdigit()}
    show = {k: w for k, (w, n) in english.items() if n >= 60 and (w.islower() or w == "I" or w.startswith("I'"))}
    out = {w: after for w, after in table("en", src, set(english), show).items() if not (w in by_hand and english[w][1] < 100)}
    # How each Bangla word is best written in Latin letters: the hand-kept list first
    latin, spelled = {}, defaultdict(set)
    for s, weight, word in read("romanized"):
        rank = (by_hand.get(s, 0), int(weight))
        if rank[0]:
            spelled[word].add(s)
        if rank > (0, 0) and rank > latin.get(word, ((0, 0), ""))[0]:
            latin[word] = (rank, s)
    bangla = {w: int(n) for w, n in read("bangla")}
    for word, after in table("bn", src, set(bangla), {w: w for w, n in bangla.items() if n > 0}).items():
        out[word] = after
        banglish = [latin[b][1] for b in after if b in latin]
        if word in latin and banglish:
            # bhalo and valo are followed by the same words
            for s in {latin[word][1]} | spelled[word]:
                out.setdefault(s, banglish)
    with open(f"{assets}/next.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(f"{w}\t{' '.join(after)}" for w, after in sorted(out.items())))
    print("next.txt", len(out), flush=True)


if __name__ == "__main__":
    from concurrent.futures import ProcessPoolExecutor
    sys.stdout.reconfigure(encoding="utf-8")
    src, assets, out_dir, *only = sys.argv[1:]
    lines = open(f"{assets}/languages.txt", encoding="utf-8").read().splitlines()
    with ProcessPoolExecutor(5) as pool:
        builtin = pool.submit(build_builtin, src, assets) if not only or "en" in only else None
        jobs = [line if line.startswith("#") or only and line.split("\t")[0] not in only else pool.submit(build_list, line.split("\t"), src, out_dir) for line in lines]
        lines = [j if isinstance(j, str) else j.result() for j in jobs]
        if builtin:
            builtin.result()
    with open(f"{assets}/languages.txt", "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
