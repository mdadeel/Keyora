"""Builds app/src/main/assets/{bangla,romanized,next}.txt, the offline lists behind Bangla and Banglish suggestions.

Usage: python -I tools/build_words.py <sources dir> <assets dir>

The sources dir holds:
  bn_50k.txt                          github.com/hermitdave/FrequencyWords, content/2018/bn (CC BY-SA 4.0)
  bn.translit.sampled.{train,dev,test}.tsv   Google's Dakshina dataset, bn/lexicons (CC BY-SA 4.0)
  ben.bz2, eng.bz2                    tatoeba.org exports, per_language/<lang>/<lang>_sentences.tsv.bz2 (CC BY 2.0 FR)

bangla.txt     "word<TAB>frequency", sorted; frequency 0 is a real word that is never suggested
romanized.txt  "latin<TAB>weight<TAB>bangla"; banglish.txt, kept by hand, outranks it; weight 0 is known but never suggested, -1 is for Avro only
next.txt       "word<TAB>next next next", most likely first
"""
import bz2
import math
import re
import sys
import unicodedata
from collections import Counter, defaultdict

BANGLA_WORDS = 20_000
ROMANIZED_WORDS = 9_000  # of the most common Bangla words, how many get Latin spellings
HASANTA, NUKTA = "\u09cd", "\u09bc"

CONSONANTS = {
    "ক": "k", "খ": "kh", "গ": "g", "ঘ": "gh", "ঙ": "ng", "চ": "ch", "ছ": "ch", "জ": "j", "ঝ": "jh", "ঞ": "n",
    "ট": "t", "ঠ": "th", "ড": "d", "ঢ": "dh", "ণ": "n", "ত": "t", "থ": "th", "দ": "d", "ধ": "dh", "ন": "n",
    "প": "p", "ফ": "f", "ব": "b", "ভ": "bh", "ম": "m", "য": "j", "র": "r", "ল": "l", "শ": "sh", "ষ": "sh",
    "স": "s", "হ": "h", "ড" + NUKTA: "r", "ঢ" + NUKTA: "rh", "য" + NUKTA: "y", "ৎ": "t",
}
SIGNS = {"া": "a", "ি": "i", "ী": "i", "ু": "u", "ূ": "u", "ৃ": "ri", "ে": "e", "ৈ": "oi", "ো": "o", "ৌ": "ou"}
VOWELS = {"অ": "o", "আ": "a", "ই": "i", "ঈ": "i", "উ": "u", "ঊ": "u", "ঋ": "ri", "এ": "e", "ঐ": "oi", "ও": "o", "ঔ": "ou"}
MARKS = {"ং": "ng", "ঃ": "", "ঁ": ""}
# The other ways people write the same sound
VARIANTS = [("chch", "cch"), ("chch", "ch"), ("chch", "ss"), ("bh", "v"), ("sh", "s"), ("s", "sh"), ("ch", "c"), ("ch", "s"), ("ch", "chh"), ("kkh", "kh"), ("f", "ph"), ("j", "z"), ("ya", "e"), ("ya", "a")]


def norm(word):
    # NFC writes ড় ঢ় য় as letter + nukta, the way Keyora's own keys type them
    return unicodedata.normalize("NFC", word).replace("\u200c", "").replace("\u200d", "")


def spell(word):
    """Bangla word -> its usual Banglish spelling: "করছি" -> "korchi"."""
    word = word.replace("জ" + HASANTA + "ঞ", "গ" + HASANTA + "গ").replace("ক" + HASANTA + "ষ", "ক" + HASANTA + "খ")
    units = re.findall(rf"[ক-হ]{NUKTA}?|ৎ|.", word)
    out = []  # [latin, kind]: C consonant, V vowel, o the vowel a bare consonant carries
    for i, u in enumerate(units):
        after = units[i + 1] if i + 1 < len(units) else ""
        if u in CONSONANTS:
            if i and units[i - 1] == HASANTA and u in "যবম":
                # A joined য or ব is hardly heard: ব্যবসা babsa, বিশ্ব bissho
                if u == "ম":
                    out.append([CONSONANTS[u], "C"])
                elif u == "য" and after == "া":
                    out.append(["y", "C"])
                elif i == 2:
                    # At the start of a word: ব্যথা betha, স্বামী shami
                    if u == "য" and after not in SIGNS:
                        out.append(["e", "V"])
                    continue
                else:
                    out.append([out[-1][0], "C"])
            else:
                out.append([CONSONANTS[u], "C"])
            if after not in SIGNS and after != HASANTA and u != "ৎ":
                out.append(["o", "o"])
        elif u in SIGNS:
            out.append([SIGNS[u], "V"])
        elif u in VOWELS:
            out.append([VOWELS[u], "V"])
        elif u in MARKS:
            out.append([MARKS[u], "M"])
    keep = []
    for i, (latin, kind) in enumerate(out):
        if kind == "o":
            nxt = [k for _, k in out[i + 1:i + 3]]
            joined = i >= 2 and out[i - 2][1] == "C"
            if not nxt and not joined and i > 1:
                continue  # last consonant: কখন kokhon
            # Between a syllable and a full one the vowel drops: আমরা amra, করছি korchi
            if len(nxt) == 2 and nxt[0] == "C" and nxt[1] == "V" and i >= 3 and out[i - 2][1] in "Vo" and keep[-2:-1]:
                continue
        keep.append(latin)
    return re.sub(r"(.)\1{2,}", r"\1\1", "".join(keep))


def spellings(word):
    base = spell(word)
    forms = [base]
    if word[-1] in "বলত" + NUKTA and not base.endswith("o"):
        forms.append(base + "o")  # যাব jabo, ছিল chilo, বড় boro
    for form in list(forms):
        for a, b in VARIANTS:
            if a in form and not (a == "s" and "sh" in form):
                forms.append(form.replace(a, b))
    if len(base) <= 4 and base.count("a") == 1:
        forms.append(base.replace("a", "aa"))  # গান gaan
    return list(dict.fromkeys(forms))


def read_words(path):
    out = {}
    for line in open(path, encoding="utf-8"):
        word, freq = line.rstrip("\n").split("\t")
        out[word.lower()] = (word, int(freq))
    return out


def swaps(word):
    return {word[:i] + word[i + 1] + word[i] + word[i + 2:] for i in range(len(word) - 1)}


def is_stuck(latin, english):
    """An English word with a Bangla ending, like "companyir": fine to type, but clutter when offered."""
    return latin not in NOT_STUCK and english.get(latin, ("", 0))[1] < 100 and any(
        len(latin) - len(end) >= 5 and latin.endswith(end) and english.get(latin[:-len(end)], ("", 0))[1] >= 100 for end in ENDINGS)


def sentences(path):
    for line in bz2.open(path, "rt", encoding="utf-8"):
        yield line.rstrip("\n").split("\t")[2]


def pairs(lines, pattern):
    count = defaultdict(Counter)
    for text in lines:
        # Pairs never cross punctuation
        for part in re.split(r"[^\w\s'’\u0980-\u09FF]|[।॥]", norm(text).lower().replace("’", "'")):
            words = re.findall(pattern, part)
            for a, b in zip(words, words[1:]):
                count[a][b] += 1
    return count


def main(src, assets):
    english = read_words(f"{assets}/words.txt")

    freq = Counter()
    for line in open(f"{src}/bn_50k.txt", encoding="utf-8"):
        word, n = line.split()
        word = norm(word)
        if re.fullmatch(r"[\u0985-\u09B9\u09BC-\u09CE\u0981-\u0983]+", word) and word[0] not in SIGNS and word[0] not in MARKS and (len(word) > 1 or word in "এওঐ"):
            freq[word] += int(n)

    attested = defaultdict(Counter)
    for part in ("train", "dev", "test"):
        for line in open(f"{src}/bn.translit.sampled.{part}.tsv", encoding="utf-8"):
            word, latin, n = line.rstrip("\n").split("\t")
            if re.fullmatch("[a-z]+", latin.lower()):
                attested[norm(word)][latin.lower()] += int(n)

    ranked = [w for w, _ in freq.most_common()]
    ranked = ranked[:BANGLA_WORDS]
    top, low = math.log(freq[ranked[0]]), math.log(freq[ranked[-1]])
    scale = {w: (math.log(freq[w]) - low) / (top - low) for w in ranked}

    def is_blocked(word):
        return word in NAMES or any(word == b or (len(b) > 3 and word.startswith(b)) for b in BLOCKED)

    bangla = [f"{w}\t{0 if is_blocked(w) else round(50 + 190 * scale[w])}" for w in sorted(ranked)]

    # Slips on the commonest English words ("teh", "adn") must still be fixed
    common = {w for w, (_, f) in english.items() if f >= 165}
    slips = {s for w in common if len(w) > 2 for s in swaps(w)} - set(english)
    slips |= {w.replace("'", "") for w in english if "'" in w and english[w][1] >= 60 and not w.endswith("'s")}

    best = {}
    for word in ranked[:ROMANIZED_WORDS]:
        seen = attested[word]
        made = spellings(word)
        total = sum(seen.values()) or 1
        score = Counter({s: 0.35 for s in made})
        score[made[0]] = 0.9
        if made[0] + "o" in made:
            score[made[0] + "o"] = 0.7
        for s, n in seen.items():
            if n > 1 or s in made or len(seen) == 1:
                score[s] += n / total + 0.2
        main_two = [s for s, _ in score.most_common(2)]
        for s, sure in score.items():
            if not 2 <= len(s) <= 24:
                continue
            value = freq[word] * sure
            if s in best and best[s][0] >= value:
                continue
            eng = english.get(s)
            if s in slips or (eng and eng[0].islower() and eng[1] >= 100):
                weight = -1
            elif is_blocked(word) or s not in main_two:
                weight = 0
            else:
                weight = max(1, round(30 * scale[word]))
            best[s] = (value, weight, word)
    romanized = [f"{s}\t{0 if w > 0 and is_stuck(s, english) else w}\t{b}" for s, (_, w, b) in sorted(best.items())]

    # How each Bangla word is best written in Latin letters: the hand-kept list first
    by_hand = {w: int(n) for w, n in re.findall(r"^([a-z]+)\t(\d+)", open(f"{assets}/banglish.txt", encoding="utf-8").read(), re.M)}
    latin = {}
    for s, (_, weight, word) in best.items():
        rank = (by_hand.get(s, 0), weight)
        if rank > (0, 0) and rank > latin.get(word, ((0, 0), ""))[0]:
            latin[word] = (rank, s)

    known = set(ranked)
    nexts = []
    for a, after in sorted(pairs(sentences(f"{src}/eng.bz2"), r"[a-z']+").items()):
        if a not in english or sum(after.values()) < 60:
            continue
        good = [english[b][0] for b, n in after.most_common(20) if n >= 5 and b in english and english[b][1] >= 60
                and (english[b][0].islower() or english[b][0] == "I" or english[b][0].startswith("I'"))][:6]
        if good and not (a in by_hand and english[a][1] < 100):
            nexts.append(f"{a}\t{' '.join(good)}")
    used = {line.split("\t")[0] for line in nexts}
    for a, after in sorted(pairs(sentences(f"{src}/ben.bz2"), r"[\u0980-\u09E5]+").items()):
        good = [b for b, n in after.most_common(12) if n >= 2 and b in known and not is_blocked(b)][:6]
        if a in known and good:
            nexts.append(f"{a}\t{' '.join(good)}")
            banglish = [latin[b][1] for b in good if b in latin]
            if a in latin and banglish and latin[a][1] not in used:
                nexts.append(f"{latin[a][1]}\t{' '.join(banglish)}")

    for name, lines in (("bangla", bangla), ("romanized", romanized), ("next", nexts)):
        with open(f"{assets}/{name}.txt", "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(lines))
        print(name, len(lines))


ENDINGS = "er der ke te ir ta ti r e gulo guli ra re tar tir ter y o".split()
# Real Bangla that only looks like one
NOT_STUCK = set("benche bertho charte marche nicher porche ranger shaper shorto singher singho".split())

# Real words, so they are left alone, but never offered
BLOCKED = set(map(norm, """চোদ চুদ চোদা চুদি মাগি মাগী খানকি খানকির বেশ্যা মাদারচোদ বাইনচোদ বানচোদ বোকাচোদা গুদ ভোদা ধোন বাড়া
নিগ্রো নিগার হারামজাদা হারামজাদি হারামি হারামী কুত্তারবাচ্চা শালা শালী পাছা মাই যৌনসঙ্গম ধর্ষণ জারজ বেজন্মা চুতমারানি হিজড়া মালাউন ফাক ফাকিং""".split()))
# The Bangla list comes from film subtitles: these people are in the films, not in anyone's messages
NAMES = {norm(name + end) for name in """জ্যাক হ্যারি জর্জ পিটার ফ্র্যাঙ্ক ফ্রাঙ্ক শার্লক ডেভিড জনি কুপার স্যাম এরিক হেনরি মেরি চার্লি ওয়েন চার্লস টম কার্ল বেন
রবার্ট জেমস মারটি মারটিন ডন বব মাইক লুসি থমাস ক্রিস আর্থার বিলি লোগান জিম পার্কার মাইকেল ডেভ ড্যানি ব্রুস স্কট সলোমন রজার এডি বেঞ্জামিন অস্কার হিউ টনি স্টিফেন
এডওয়ার্ড মার্ক ব্যাটম্যান ব্রায়ান হিউজ জেন সারাহ সাইমন অ্যান ফিশার ব্যারি উডি ফিলিপ অ্যান্ডি লুকাস জিউস ইভা জোস টমি ক্লার্ক কেট কেভিন লুক এলিস ডানা জেসি রিচার্ড
ডেনিস ডেরেক জেফ টবি পিট গর্ডন ভিনসেন্ট টার্নার অ্যালান নিক ওয়াকার ব্রেন্ডা রিকো এমিলি মরিস ল্যারি ব্রুণো মিলার লরা জিনি ববি প্যাট্রিক ট্রিনিটি টেড লুইস ড্যান মিলস গোথাম
হেলেন সুপারম্যান গ্রূ জেসন এন্ডারসন লিন নরম্যান ডাল্টন জোন্স জশ অ্যালেন জোসেফ স্টিভ ইউজিন ড্যানিয়েল নোয়া মোরালেস পার্ল মার্শাল ডিনো এমিল ফ্রেড গেন্ডালফ ক্যালেব জেপি টমের
জন জো রন রাচেল মাইকেল রস মনিকা চ্যান্ডলার জোয়ি ফিবি ওয়াটসন হোমস""".split() for end in ("", "ের", "র", "কে", "রে", "ও")} - set(map(norm, ("জনকে", "জনের", "রসের", "বেনের", "জোরে", "জোর", "জনও", "জন", "রস", "রসকে")))

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
