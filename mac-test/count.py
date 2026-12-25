#!/usr/bin/env python3
"""python3 -I count.py r.X.Z.bcr [height, 384 or 256] : how many chunks a region file holds, or how it is broken"""
import gzip, sys
h = int(sys.argv[2]) if len(sys.argv) > 2 else 384
try:
    d = gzip.open(sys.argv[1]).read()
    p, n = 4, 0
    for _ in range(1024):
        if d[p] > 1: raise ValueError('malformed')
        n += d[p]; p += 1 + 64 * h * d[p]
    print(n)
except Exception as e: print('unreadable:', e)
