"""Pack English words with their frequency, and the pair/triple model, into english.bin.
Words come from a spelling dictionary (word-list, MIT) plus names and short forms common in everyday text."""
import math, pickle, re, struct
from collections import Counter, defaultdict
from common import DATA
OUT = "../app/src/main/assets"; Q = 12.0; NLM = 50000
q8 = lambda c: max(0, min(255, round(c * Q)))
bad = re.compile(r"fuck|shit|cunt|nigg|faggot|bitch|whore|slut|cock$|cocks$|dick$|dicks$|dickhead|pussy|wank|twat|porn|^rape|rapist")
low, cap, B, T = pickle.load(open(f"{DATA}/work/english.pkl", "rb"))
real = set(open(f"{DATA}/en/wl/package/words.txt").read().split()) | {"i", "a"}
full = Counter()
for l in open(f"{DATA}/en/en_full.txt", encoding="utf8"):
    w, c = l.rsplit(" ", 1); c = int(c)
    if c < 3: break
    if re.fullmatch(r"[a-z]+", w): full[w] = c
scale = sum(full.values()) / sum(low.values())
freq = {}; RARE = 0.5
for w in set(full) | set(low) | {w for w in real if len(w) <= 16}:
    if bad.search(w) or len(w) > 24 or len(w) == 1 and w not in "ai": continue
    base = w.split("'")[0]; f = low[w] * scale if low[w] >= 30 else min(full[w], 60 * scale)
    if "'" in w:
        ok = low[w] >= 40 and w.split("'", 1)[1] in ("s", "t", "re", "ve", "ll", "d", "m", "clock") and (base in real or cap[base.capitalize()] > 50 or w in ("i'm",))
        f = low[w] * scale
    elif w in real: ok = True
    else:                                            # names, places, brands: nearly always with a capital; also ok, tv, hmm ...
        ok = low[w] >= 30 and cap[w.capitalize()] + cap[w.upper()] > 0.6 * low[w] or low[w] >= 1500
        if w[0] == "i" and low["l" + w[1:]] > low[w]: ok = False     # "Iast": a misread l
    if ok: freq[w] = max(f, RARE)           # words never met in the text come last
for w in "google facebook whatsapp youtube instagram bangladesh dhaka chittagong sylhet kolkata bangla bengali messenger android email wifi online offline selfie app apps video shishir".split(): freq[w] = max(freq.get(w, 0), 3000)
SHOWN = {"youtube": "YouTube", "whatsapp": "WhatsApp", "wifi": "WiFi", "tv": "TV", "bengali": "Bengali", "ok": "ok"}
def shown(w):
    """The way it is usually written inside a sentence."""
    if w in SHOWN: return SHOWN[w]
    if w == "i" or w.startswith("i'"): return "I" + w[1:]
    if w in "shishir google facebook instagram bangladesh dhaka chittagong sylhet kolkata bangla messenger android".split(): return w.capitalize()
    forms = {f: cap[f] for f in (w, w.capitalize(), w.upper())}
    f = max(forms, key=forms.get)
    return f if f == w or forms[f] >= 5 and forms[f] > 3 * forms[w] and (w not in real or forms[f] > 6 * forms[w]) else w
by = sorted(freq, key=lambda w: -freq[w]); Z = sum(freq.values())
lm = set(by[:NLM])
words = sorted(by); ids = {w: i for i, w in enumerate([w for w in words if w in lm])}; n = len(ids); ids["<s>"] = n
def group(cnts, least, top):
    g = defaultdict(list)
    for k, c in cnts.items():
        if c >= least and all(w in ids for w in k): g[tuple(ids[w] for w in k[:-1])].append((ids[k[-1]], c))
    out = {}
    for h, l in g.items():
        tot = sum(c for _, c in l) + 6; l.sort(key=lambda t: -t[1])
        out[h] = [(w, q8(-math.log((c - 0.7) / tot))) for w, c in l[:top]]
    return out
bi, tri = group(B, 3, 80), group(T, 4, 10)
ints = lambda a: struct.pack(f">{len(a)}i", *a); shorts = lambda a: struct.pack(f">{len(a)}H", *a)
with open(f"{OUT}/english.bin", "wb") as f:
    blob = "\n".join(shown(w) for w in words).encode() + b"\n"
    f.write(ints([len(words), len(blob)])); f.write(blob); f.write(bytes(q8(-math.log(freq[w] / Z)) for w in words)); f.write(bytes(int(w in lm) for w in words))
with open(f"{OUT}/english_next.bin", "wb") as f:
    off, ws, cs = [0], [], []
    for h in range(n + 1):
        for w, c in sorted(bi.get((h,), [])): ws.append(w); cs.append(c)
        off.append(len(ws))
    f.write(ints([n, len(ws)])); f.write(ints(off)); f.write(shorts(ws)); f.write(bytes(cs)); pairs = len(ws)
    keys = sorted(tri); off, ws, cs = [0], [], []
    for h in keys:
        for w, c in sorted(tri[h]): ws.append(w); cs.append(c)
        off.append(len(ws))
    f.write(ints([len(keys), len(ws)])); f.write(shorts([k[0] for k in keys])); f.write(shorts([k[1] for k in keys])); f.write(ints(off)); f.write(shorts(ws)); f.write(bytes(cs))
import os
print(len(words), "words", pairs, "pairs", len(ws), "triples", [os.path.getsize(f"{OUT}/{x}") // 1024 for x in ("english.bin", "english_next.bin")], "KB")
S = [shown(w) for w in by]; print(S[:60]); print([w for w in S if w[0].isupper()][:80]); print([w for w in by if w not in real][::400])
print({w: w in freq for w in ("procrastination", "don't", "definitely", "embarrass", "accommodate", "entrepreneur", "shishir")})
