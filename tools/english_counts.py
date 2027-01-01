"""Count English words, pairs and triples in everyday text (OpenSubtitles, from OPUS)."""
import sys, re, gzip, pickle, zlib
from collections import Counter
from multiprocessing import Pool
from common import DATA
TOKEN = re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)*|[.?!,;:\"()\[\]-]|\S")
SHARDS, LINES = 4, 18_000_000

def lines(path):
    """Also reads the start of a gzip file whose download was cut short."""
    d = zlib.decompressobj(31); rest = b""
    with open(path, "rb") as f:
        while chunk := f.read(1 << 20):
            parts = (rest + d.decompress(chunk)).split(b"\n"); rest = parts.pop()
            yield from parts

def count(job):
    path, shard, limit = job
    low, cap, b, t, seen = Counter(), Counter(), Counter(), Counter(), set()
    for i, raw in enumerate(lines(path)):
        if i >= limit: break
        if i % SHARDS != shard: continue
        h = hash(raw)
        if h in seen: continue                       # the same subtitle line again and again teaches nothing
        seen.add(h)
        s = raw.decode("utf8", "ignore").replace("’", "'")
        if s.isupper(): continue
        x, y = "<s>", "<s>"; start = True
        for w in TOKEN.findall(s):
            if not w[0].isalpha():
                if w in ".?!": x, y, start = "<s>", "<s>", True
                elif w not in ",-'": x = y = None; start = True
                continue
            k = w.lower()
            low[k] += 1
            if not start: cap[w] += 1                # its usual capitals, away from the start of a sentence
            if y: b[y, k] += 1
            if x and y and (x, y) != ("<s>", "<s>"): t[x, y, k] += 1
            x, y, start = y, k, False
    return low, cap, Counter({k: c for k, c in b.items() if c > 1}), Counter({k: c for k, c in t.items() if c > 1})

if __name__ == "__main__":
    jobs = [(f"{DATA}/en/subs.en.gz", s, LINES) for s in range(SHARDS)]
    out = [Counter() for _ in range(4)]
    with Pool(4) as p:
        for r in p.imap_unordered(count, jobs):
            for a, c in zip(out, r): a.update(c)
    print([len(c) for c in out], out[0].most_common(5))
    pickle.dump(out, open(f"{DATA}/work/english.pkl", "wb"))
