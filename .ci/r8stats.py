"""Share of classes, methods and fields that R8 renamed, from mapping.txt."""
import re, sys
c = [0, 0]; m = [0, 0]; f = [0, 0]
for l in open(sys.argv[1], errors="replace"):
    if l.startswith("#") or l.lstrip().startswith("#"): continue
    x = re.match(r"^(\S+) -> (\S+):$", l)
    if x: c[1] += 1; c[0] += x[1] != x[2]; continue
    x = re.match(r"^\s+(?:\d+:\d+:)?\S+ ([^\s(]+)(\(.*?\))?(?::\d+)*(?::\d+)? -> (\S+)$", l)
    if x:
        t = m if x[2] else f; t[1] += 1; t[0] += x[1].split(".")[-1] != x[3]
for n, t in (("classes", c), ("methods", m), ("fields", f)):
    print(f"R8STAT|{n}|renamed {t[0]} of {t[1]} ({100*t[0]/max(1,t[1]):.0f}%)")
