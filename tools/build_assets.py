"""Builds app/src/main/assets/{words,emoji}.txt.

Usage: python -I tools/build_assets.py <en_US combined word list> <emoji-test.txt> <assets dir>
"""
import re
import sys

MIN_FREQ = 20  # rarer words are mostly noise and slow the first load


def words(src):
    best = {}
    for line in open(src, encoding="utf-8"):
        m = re.match(r" word=([^,]+),f=(\d+)", line)
        if not m or "not_a_word=true" in line:
            continue
        word, freq = m.group(1), int(m.group(2))
        if not re.fullmatch(r"[A-Za-z']+", word) or (len(word) == 1 and word not in "aI"):
            continue
        if freq < MIN_FREQ:
            continue
        rank = freq + (20 if word.islower() else 0)  # prefer "may" over "May"
        blocked = "possibly_offensive=true" in line or "flags=offensive" in line
        old = best.get(word.lower())
        if old is None or rank > old[0]:
            best[word.lower()] = (rank, word, 0 if blocked else freq)
    return [f"{w}\t{f}" for _, (_, w, f) in sorted(best.items())]


def emoji(src):
    tone = re.compile("[\U0001F3FB-\U0001F3FF]")
    group, groups, tones = "", {}, {}
    for line in open(src, encoding="utf-8"):
        if line.startswith("# group: "):
            group = line[9:].strip()
        m = re.match(r"([0-9A-F ]+?)\s*; fully-qualified\s*# \S+ E\S+ (.+)", line)
        if not m or group == "Component":
            continue
        char = "".join(chr(int(c, 16)) for c in m.group(1).split())
        found = tone.findall(char)
        if not found:
            groups.setdefault(group, []).append((char, m.group(2)))
        elif len(set(found)) == 1:
            tones.setdefault(tone.sub("", char).replace("\ufe0f", ""), []).append(char)
    out = []
    for name, items in groups.items():
        out.append("#" + name)
        for char, label in items:
            variants = tones.get(char.replace("\ufe0f", ""), [])
            out.append(f"{char}\t{label}\t{' '.join(variants) if len(variants) == 5 else ''}")
    return out


if __name__ == "__main__":
    for name, lines in (("words", words(sys.argv[1])), ("emoji", emoji(sys.argv[2]))):
        with open(f"{sys.argv[3]}/{name}.txt", "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(lines))
        print(name, len(lines))
