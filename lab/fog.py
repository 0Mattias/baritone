#!/usr/bin/env python3
"""fog.py IN OUT SINCE: night light turns the dark violet haze of the warped forest into a glaring pink. This makes it dark again"""
import subprocess, sys, numpy as np
a, b, since = sys.argv[1], sys.argv[2], int(sys.argv[3]); W, H = 1280, 720; k = 0  # SINCE: the first picture that is in the Nether
r = subprocess.Popen(["ffmpeg", "-v", "error", "-i", a, "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], stdout=subprocess.PIPE)
w = subprocess.Popen(["ffmpeg", "-v", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", "30", "-i", "-", "-c:v", "libx264", "-crf", "16", "-preset", "fast", "-pix_fmt", "yuv420p", b], stdin=subprocess.PIPE)
while len(buf := r.stdout.read(W * H * 3)) == W * H * 3:
    k += 1
    if k <= since:
        w.stdin.write(buf); continue
    p = np.frombuffer(buf, np.uint8).reshape(H, W, 3).astype(np.float32)
    m = np.clip((np.minimum(p[..., 0], p[..., 2]) - p[..., 1] - 12) / 180, 0, 1)[..., None]
    p = p - m * (np.array([255, 60, 255], np.float32) - np.array([58, 24, 66], np.float32))
    w.stdin.write(np.clip(p, 0, 255).astype(np.uint8).tobytes())
w.stdin.close(); w.wait()
