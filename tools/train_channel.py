"""Learn how each Bangla letter gets typed in English letters, from Dakshina."""
import pickle, math, sys
from collections import Counter, defaultdict
from multiprocessing import Pool
from common import *
SEED = {'অ':'o a','আ':'a aa','ই':'i','ঈ':'i ee','উ':'u','ঊ':'u oo','ঋ':'ri rri','এ':'e a','ঐ':'oi','ও':'o w','ঔ':'ou',
'ক':'k c','খ':'kh','গ':'g','ঘ':'gh','ঙ':'ng n','চ':'ch c','ছ':'ch chh s','জ':'j z','ঝ':'jh','ঞ':'n','ট':'t','ঠ':'th t','ড':'d','ঢ':'dh d','ণ':'n',
'ত':'t th','থ':'th','দ':'d','ধ':'dh d','ন':'n','প':'p','ফ':'f ph','ব':'b v','ভ':'bh v','ম':'m','য':'j y z','র':'r','ল':'l','শ':'sh s','ষ':'sh s','স':'s sh','হ':'h',
'া':'a aa','ি':'i e','ী':'i ee','ু':'u oo','ূ':'u oo','ৃ':'ri','ে':'e','ৈ':'oi ai','ো':'o','ৌ':'ou au','্':'','ৎ':'t','ং':'ng n','ঃ':'h','ঁ':'n','ড়':'r','ঢ়':'rh r','য়':'y'}
SEED = {norm(k): (v.split() or ['']) for k, v in SEED.items()}
MAXL = 4
def seed_cost(c, r):
    if r in SEED.get(c, []): return 0.7
    if r == '': return 1.5 if c in 'ঁঃ্ং' or c in VOWEL_SIGNS or c == '\u09df' else 4.5
    if r[-1] in 'oa' and r[:-1] in SEED.get(c, []) and r[:-1]: return 1.4
    return 4.0 + 2.0 * len(r)
COST = None
def cost(ctx, r):
    if COST is None: return seed_cost(ctx[0], r)
    return COST[0].get((ctx, r), COST[1].get((ctx[0], r), 14.0))
def align(w, r):
    n, m = len(w), len(r); INF = 1e9
    best = [[INF]*(m+1) for _ in range(n+1)]; back = [[0]*(m+1) for _ in range(n+1)]
    best[0][0] = 0
    for i in range(n):
        ctx = (w[i], prev_class(w, i), next_class(w, i))
        for j in range(m+1):
            b = best[i][j]
            if b >= INF: continue
            for L in range(0, min(MAXL, m-j)+1):
                v = b + cost(ctx, r[j:j+L])
                if v < best[i+1][j+L]: best[i+1][j+L] = v; back[i+1][j+L] = L
    if best[n][m] >= 1e8: return None
    out, j = [], m
    for i in range(n, 0, -1):
        L = back[i][j]; out.append(((w[i-1], prev_class(w, i-1), next_class(w, i-1)), r[j-L:j])); j -= L
    return out
def init(c):
    global COST; COST = c
def job(ps):
    c = Counter()
    for w, r, k in ps:
        a = align(w, r)
        if a:
            for x in a: c[x] += k
    return c
def load(split):
    out = []
    for l in open(f"{DAK}/lexicons/bn.translit.sampled.{split}.tsv", encoding="utf8"):
        w, r, k = l.rstrip("\n").split("\t"); w = norm(w); r = r.lower()
        if good(w) and WORD.fullmatch(w) and r.isascii() and r.isalpha(): out.append((w, r, int(k)))
    return out
if __name__ == "__main__":
    P = load("train"); print(len(P), "pairs", flush=True)
    c = None
    for it in range(4):
        with Pool(4, init, (c,)) as p:
            C = Counter()
            for x in p.imap_unordered(job, [P[i::24] for i in range(24)]): C.update(x)
        low = Counter(); tl = Counter(); tc = Counter()
        for ((ch, a, b), r), k in C.items():
            low[ch, r] += k; tl[ch] += k; tc[ch, a, b] += k
        lowp = {k: v / tl[k[0]] for k, v in low.items()}
        full = {}
        for (ch, a, b) in tc:
            for (c2, r), q in lowp.items():
                if c2 == ch:
                    pr = (C.get(((ch, a, b), r), 0) + 8 * q) / (tc[ch, a, b] + 8)
                    full[(ch, a, b), r] = -math.log(pr)
        c = (full, {k: -math.log(v) for k, v in lowp.items()})
        print("round", it, "options", len(lowp), flush=True)
    pickle.dump(c, open(f"{WORK}/channel.pkl", "wb"))
    for ch in "কভশ্ৎয়ো"[:]:
        print(ch, sorted(((r, round(math.exp(-v), 3)) for (x, r), v in c[1].items() if x == ch), key=lambda t: -t[1])[:8])
