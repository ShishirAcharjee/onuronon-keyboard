"""Count words, pairs and triples in the running text."""
import gzip, sys, pickle, re
from collections import Counter
from multiprocessing import Pool
from common import *
STOP = re.compile(r"[।?!]+|\.(?=\s|$)")
SPLIT = re.compile(r"[;:\"“”(),.\[\]\d০-৯–—'‘’/|a-zA-Z]+|-")
def work(lines):
    u, b, t = Counter(), Counter(), Counter()
    for l in lines:
        for sentence in STOP.split(norm(l).strip().lstrip("-–— \"'“‘")):
            # A number, comma or bracket breaks the chain but does not start a sentence.
            ws = [w if WORD.fullmatch(w) and good(w) else None for w in SPLIT.sub(" # ", sentence).split()]
            if not ws: continue
            ws = ["<s>"] + ws
            for i, w in enumerate(ws):
                if w is None or i == 0: continue
                u[w] += 1
                if ws[i-1]:
                    b[ws[i-1], w] += 1
                    if i > 1 and ws[i-2]: t[ws[i-2], ws[i-1], w] += 1
    return u, b, Counter({k: v for k, v in t.items() if v > 1})
def chunks(f, n=40000):
    buf = []
    for l in f:
        buf.append(l)
        if len(buf) == n: yield buf; buf = []
    if buf: yield buf
if __name__ == "__main__":
    src, out = sys.argv[1:3]
    U, B, T = Counter(), Counter(), Counter()
    op = gzip.open if src.endswith("gz") else open
    with op(src, "rt", encoding="utf8", errors="ignore") as f, Pool(3) as p:
        for u, b, t in p.imap_unordered(work, chunks(f)):
            U.update(u); B.update(b); T.update(t)
    B = {k: v for k, v in B.items() if v > 1}; T = {k: v for k, v in T.items() if v > 1}
    pickle.dump((dict(U), B, T), open(out, "wb"))
    print(src, "tokens", sum(U.values()), "types", len(U), "pairs", len(B), "triples", len(T))
