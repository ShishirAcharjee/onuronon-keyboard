"""Keep only undamaged lines: most of the 2024 subtitle collection has lost its vowel signs."""
import sys, pickle
from multiprocessing import Pool
from common import *
def known():
    k = {norm(l.split()[0]) for l in open(f"{DATA}/bn_full.txt", encoding="utf8") if int(l.split()[1]) >= 5}
    return k | {w for w, c in pickle.load(open(f"{WORK}/wiki.pkl", "rb"))[0].items() if c >= 10}
K = known()
def keep(lines):
    out = []
    for l in lines:
        ws = WORD.findall(norm(l))
        signs = sum(c in VOWEL_SIGNS for w in ws for c in w); n = sum(map(len, ws))
        if ws and sum(w in K for w in ws) >= 0.85 * len(ws) and signs >= 0.15 * n: out.append(l)
    return len(lines), out
def chunks(f, n=50000):
    b = []
    for l in f:
        b.append(l)
        if len(b) == n: yield b; b = []
    if b: yield b
if __name__ == "__main__":
    a = b = 0
    with open(sys.argv[1], encoding="utf8", errors="ignore") as f, open(sys.argv[2], "w", encoding="utf8") as o, Pool(4) as p:
        for n, good_lines in p.imap(keep, chunks(f)): a += n; b += len(good_lines); o.writelines(good_lines)
    print("kept", b, "of", a)
