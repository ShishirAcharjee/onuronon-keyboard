"""Shared text handling for the data build."""
import os, re, unicodedata
DATA = os.environ.get("BK_DATA", "data")
DAK = f"{DATA}/dakshina_dataset_v1.0/bn"
WORK = f"{DATA}/work"
os.makedirs(WORK, exist_ok=True)

PRE = {"\u09a1\u09bc": "\u09dc", "\u09a2\u09bc": "\u09dd", "\u09af\u09bc": "\u09df"}
def norm(s):
    """NFC, but keep the single-codepoint ড় ঢ় য় that Bangla keyboards produce."""
    s = unicodedata.normalize("NFC", s)
    for a, b in PRE.items(): s = s.replace(a, b)
    s = s.replace("অা", "আ")          # a common typing slip for the same-looking letter
    return s.replace("\u200c", "").replace("\u200d", "")

VOWEL_SIGNS = set("ািীুূৃেৈোৌ")
HAS = "্"
LETTER = "ঁংঃঅআইঈউঊঋএঐওঔকখগঘঙচছজঝঞটঠডঢণতথদধনপফবভমযরলশষসহ" + "ািীুূৃেৈোৌ্ৎড়ঢ়য়".replace("\u09bc", "")
LETTER = "".join(sorted(set(LETTER + "\u09dc\u09dd\u09df")))
WORD = re.compile("[" + LETTER + "]+")
START_BAD = VOWEL_SIGNS | {HAS, "ঁ", "ং", "ঃ"}
def good(w):
    """Well-formed spelling: no stray signs, no doubled vowel signs."""
    if not w or w[0] in START_BAD or w[-1] == HAS and len(w) < 3: return False
    for a, b in zip(w, w[1:]):
        if b in VOWEL_SIGNS and (a in VOWEL_SIGNS or a == HAS or a in "ঁংঃৎ"): return False
        if b in VOWEL_SIGNS and a in "অআইঈউঊঋএঐওঔ": return False
        if b == HAS and (a == HAS or a in VOWEL_SIGNS): return False
    return True

def next_class(w, i):
    """What follows letter i: 0 end, 1 vowel sign, 2 hasanta, 3 anything else."""
    if i + 1 >= len(w): return 0
    c = w[i + 1]
    return 1 if c in VOWEL_SIGNS else 2 if c == HAS else 3
def prev_class(w, i):
    """0 word start, 1 joined by hasanta, 2 otherwise."""
    return 0 if i == 0 else 1 if w[i - 1] == HAS else 2
