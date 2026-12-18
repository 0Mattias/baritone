import glob, os, re, statistics, sys

d = sys.argv[1]
def read(tree):
    vals, notes, unit = {}, {}, {}
    for f in sorted(glob.glob(os.path.join(d, tree + ".plain.*.txt"))):
        for line in open(f):
            p = line.split()
            if p and p[0] == "HWBENCH":
                vals.setdefault(p[1], []).append(float(p[2])); unit[p[1]] = " ".join(p[3:])
            elif p and p[0] == "HWNOTE":
                notes.setdefault(p[1], set()).add(" ".join(p[2:]))
    for f in sorted(glob.glob(os.path.join(d, tree + ".release.*.txt"))):
        m = re.search(r"LOAD first=([\d.]+) ms firstpass=[\d.]+ ms \(\d+ regions\) warm=([\d.]+)", open(f).read())
        if m:
            vals.setdefault("release.region_load_first", []).append(float(m.group(1))); unit["release.region_load_first"] = "ms"
            vals.setdefault("release.region_load_warm", []).append(float(m.group(2))); unit["release.region_load_warm"] = "ms/region"
    return vals, notes, unit

base, bn, bu = read("base")
stack, sn, su = read("stack")
# upstream's packer only exists as the copy in the benchmark, so that is its number, and the stack's is its own packer
if "pack.upstream_copy" in base and "pack.tree" in stack:
    base["pack.chunk"] = base.pop("pack.upstream_copy"); bu["pack.chunk"] = bu["pack.upstream_copy"]
    stack["pack.chunk"] = stack.pop("pack.tree"); su["pack.chunk"] = su["pack.tree"]
    stack["pack.upstream_copy_in_stack_tree"] = stack.pop("pack.upstream_copy"); su["pack.upstream_copy_in_stack_tree"] = su["pack.upstream_copy"]
    bn["pack.hash"] = bn.pop("pack.hash_upstream_copy", set()); sn["pack.hash"] = sn.pop("pack.hash_tree", set())
    sn.pop("pack.hash_upstream_copy", None); bn.pop("pack.tree", None)
# this search works in time-limited segments, so where it cuts them depends on the machine
info = {}
for notes in (bn, sn):
    for k in [k for k in notes if k == "nether.search_4k"]:
        info.setdefault(k, []).append("; ".join(sorted(notes.pop(k))))
machine = open(os.path.join(d, "machine.txt")).read().strip() if os.path.exists(os.path.join(d, "machine.txt")) else "?"
print("### Machine\n\n```\n" + machine + "\n```\n")
print("| measure | unit | upstream | stack | change | runs |")
print("|---|---|---|---|---|---|")
higher_is_better = lambda name: name.endswith("nodes_per_s")
for name in sorted(set(base) | set(stack)):
    b = statistics.median(base[name]) if name in base else None
    s = statistics.median(stack[name]) if name in stack else None
    unit = bu.get(name) or su.get(name)
    if b and s:
        ratio = s / b if higher_is_better(name) else b / s
        change = "%.2fx" % ratio
    else:
        change = ""
    fmt = lambda v: "" if v is None else ("%.1f" % v if v >= 10 else "%.3f" % v)
    print("| %s | %s | %s | %s | %s | %d/%d |" % (name, unit, fmt(b), fmt(s), change, len(base.get(name, [])), len(stack.get(name, []))))
print("\nA change above 1x means the stack is faster. Each number is the median over fresh JVMs of a median within the JVM.\n")
print("### Same answers\n")
print("| check | upstream | stack | same |")
print("|---|---|---|---|")
for name in sorted(set(bn) | set(sn)):
    b = "; ".join(sorted(bn.get(name, []))); s = "; ".join(sorted(sn.get(name, [])))
    print("| %s | %s | %s | %s |" % (name, b, s, "yes" if b == s else "NO"))
for k, v in info.items():
    print("\n%s is time-limited, so it is not compared: upstream %s, stack %s" % (k, v[0], v[-1]))
f = os.path.join(d, "failures.txt")
if os.path.exists(f):
    print("\n### Failures\n\n```\n" + open(f).read() + "\n```")
