"""lo.py COMMAND: runs it with the machine's own loopback up. For a run that's alone in a network of its own (unshare -n), where nothing is up yet and there's no ip command"""
import fcntl, os, socket, struct, sys
with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s: fcntl.ioctl(s, 0x8914, struct.pack("16sH14x", b"lo", 0x1 | 0x40))  # SIOCSIFFLAGS, up and running
os.execvp(sys.argv[1], sys.argv[1:])
