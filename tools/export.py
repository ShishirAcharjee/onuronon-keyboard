"""Pack dictionary, word-pair/triple model and spelling model into the app's assets."""
import pickle, math, struct, os, array
from collections import defaultdict, Counter
from common import *
OUT = "../app/src/main/assets"
NW, NLM = 110000, 60000
Q = 12.0                                   # cost (-ln p) is stored as a byte, times 12
q8 = lambda c: max(0, min(255, round(c * Q)))
# Typeable, but never offered unprompted.
RUDE = set("চোদা চুদি চোদ চুদ চুদে মাগী মাগি খানকি খানকির বেশ্যা গুদ বাল বালের বাঁড়া বাড়া ধোন হারামি হারামজাদা হারামী শালা শালার কুত্তা কুত্তার চুতমারানি পোঁদ জারজ".split())
RUDE = {norm(w) for w in RUDE}

sub = Counter()
for l in open(f"{DATA}/bn_full.txt", encoding="utf8"):
    w, c = l.split(); w = norm(w)
    if WORD.fullmatch(w) and good(w) and int(c) >= 3: sub[w] += int(c)
corpora = [(pickle.load(open(f"{WORK}/wiki.pkl", "rb")), 1.0)]
if os.path.exists(f"{WORK}/subs.pkl"):     # conversational text, when available
    corpora.append((pickle.load(open(f"{WORK}/subs.pkl", "rb")), 6.0))
wiki = Counter({w: c for w, c in corpora[0][0][0].items() if c >= 6 and good(w)})
ts, tw = sum(sub.values()), sum(wiki.values())
p = {w: 0.65 * sub[w] / ts + 0.35 * wiki[w] / tw for w in set(sub) | set(wiki) if len(w) <= 24}
words = sorted(p, key=lambda w: (-p[w], w))[:NW]
Z = sum(p[w] for w in words); wid = {w: i for i, w in enumerate(words)}
uni = [-math.log(p[w] / Z) for w in words]
print("words", len(words), "first", words[:12])

# ---- trie, children contiguous, breadth first
root = {}
for i, w in enumerate(words):
    n = root
    for c in w: n = n.setdefault(c, {})
    n["id"] = i
def best(n):
    b = 255
    if "id" in n: b = 254 if words[n["id"]] in RUDE else q8(uni[n["id"]])
    for c, k in n.items():
        if len(c) == 1: b = min(b, best(k))
    n["best"] = b; return b
best(root)
order, ch, parent = [root], [0], [0]; first, cnt = [], []
i = 0
while i < len(order):
    n = order[i]; kids = sorted((c, k) for c, k in n.items() if len(c) == 1)
    first.append(len(order)); cnt.append(len(kids))
    for c, k in kids: order.append(k); ch.append(ord(c) - 0x980); parent.append(i)
    i += 1
N = len(order); ids = [n.get("id", -1) for n in order]; wnode = [0] * len(words)
for i, x in enumerate(ids):
    if x >= 0: wnode[x] = i
def ints(a): return struct.pack(f">{len(a)}i", *a)
def shorts(a): return struct.pack(f">{len(a)}H", *a)
with open(f"{OUT}/words.bin", "wb") as f:
    f.write(ints([N, len(words)])); f.write(bytes(ch)); f.write(bytes(cnt)); f.write(bytes(n["best"] for n in order))
    f.write(ints(first)); f.write(ints(parent)); f.write(ints(ids)); f.write(ints(wnode)); f.write(bytes(q8(c) for c in uni))

# ---- word pairs and triples; id NLM stands for "start of sentence"
lid = {w: i for w, i in wid.items() if i < NLM}; lid["<s>"] = NLM
B, T = Counter(), Counter()
for (u, b, t), k in corpora:
    for (x, y), c in b.items():
        if x in lid and y in lid and (c >= 3 or k > 1): B[lid[x], lid[y]] += c * k
    for (x, y, z), c in t.items():
        if x in lid and y in lid and z in lid: T[lid[x], lid[y], lid[z]] += c * k
def group(cnts, keylen, top, D):
    g = defaultdict(list)
    for k, c in cnts.items(): g[k[:keylen]].append((k[-1], c))
    out = {}
    for h, l in g.items():
        tot = sum(c for _, c in l) + 4
        l.sort(key=lambda t: -t[1])
        out[h] = [(w, q8(-math.log((c - D) / tot))) for w, c in l[:top]]
    return out
bi = group(B, 1, 120, 0.6); tri = group(T, 2, 12, 0.6)
with open(f"{OUT}/ngrams.bin", "wb") as f:
    off, ws, cs = [0], [], []
    for h in range(NLM + 1):
        for w, c in sorted(bi.get((h,), [])): ws.append(w); cs.append(c)
        off.append(len(ws))
    f.write(ints([NLM, len(ws)])); f.write(ints(off)); f.write(shorts(ws)); f.write(bytes(cs))
    print("pairs kept", len(ws))
    keys = sorted(tri); off, ws, cs = [0], [], []
    for h in keys:
        for w, c in sorted(tri[h]): ws.append(w); cs.append(c)
        off.append(len(ws))
    f.write(ints([len(keys), len(ws)])); f.write(shorts([k[0] for k in keys])); f.write(shorts([k[1] for k in keys]))
    f.write(ints(off)); f.write(shorts(ws)); f.write(bytes(cs))
    print("triples kept", len(ws))

# ---- spelling model
full, _ = pickle.load(open(f"{WORK}/channel.pkl", "rb"))
rows = {}
for ((c, a, b), r), v in full.items():
    if v < 9.5: rows[c, a, b, r] = v
# Chat habits that the dataset, typed carefully, rarely shows: dropped vowels (tmi, kmn).
for c in {k[0] for k in rows}:
    for a in range(3):
        for b in range(4):
            if c in VOWEL_SIGNS: rows[c, a, b, ""] = min(rows.get((c, a, b, ""), 99), 4.0)
with open(f"{OUT}/spelling.bin", "wb") as f:
    f.write(ints([len(rows)]))
    for (c, a, b, r), v in sorted(rows.items()):
        f.write(struct.pack(">BBBB4sH", ord(c) - 0x980, a, b, len(r), r.encode().ljust(4, b"\0"), round(v * 1000)))
    print("spelling rows", len(rows))

for x in sorted(os.listdir(OUT)): print(x, os.path.getsize(f"{OUT}/{x}") // 1024, "KB")
