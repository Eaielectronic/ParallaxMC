#!/usr/bin/env python3
import re
import sys
from pathlib import Path

FILE = Path(__file__).resolve().parents[1] / "doc" / "blocs-vivants.md"
ROW = re.compile(r"^\| `([a-z0-9_]+)` \|")
COLS = {"chantier": 0, "relie": 1, "relié": 1}


def load():
    return FILE.read_text(encoding="utf-8").splitlines()


def save(lines):
    FILE.write_text("\n".join(lines) + "\n", encoding="utf-8")


def cells(line):
    return [c.strip() for c in line.strip().strip("|").split("|")]


def build(parts):
    return ("| " + " | ".join(parts) + " |").replace("|  |", "| |")


def find(lines, ident):
    hits = []
    for i, l in enumerate(lines):
        m = ROW.match(l)
        if not m:
            continue
        parts = cells(l)
        if m.group(1) == ident or re.search(r"(^|[\s(,])" + re.escape(ident) + r"([\s),]|$)", parts[2]):
            hits.append(i)
    return hits


def mark(ident, what, value):
    lines = load()
    hits = find(lines, ident)
    if not hits:
        print(f"introuvable : {ident}")
        return False
    cols = [0, 1] if what in ("tout", "les-deux") else [COLS[what]]
    for i in hits:
        parts = cells(lines[i])
        for c in cols:
            parts[3 + c] = "oui" if value else "non"
        lines[i] = build(parts)
        print(lines[i][:110])
    save(lines)
    return True


def state():
    section = None
    total = [0, 0, 0]
    rows = []
    cur = None
    for l in load():
        if l.startswith("## "):
            section = l[3:].strip()
            cur = [section, 0, 0, 0]
            rows.append(cur)
            continue
        if ROW.match(l) and cur is not None:
            parts = cells(l)
            a, b = parts[3] == "oui", parts[4] == "oui"
            cur[1] += 1
            cur[2] += a
            cur[3] += b
            total[0] += 1
            total[1] += a
            total[2] += b
    for name, n, a, b in rows:
        if n:
            print(f"{name:<34} {a:>3}/{n:<3} chantier   {b:>3}/{n:<3} relié")
    print(f"{'TOTAL':<34} {total[1]:>3}/{total[0]:<3} chantier   {total[2]:>3}/{total[0]:<3} relié")


def todo(what):
    col = COLS.get(what, 0)
    for l in load():
        m = ROW.match(l)
        if m and cells(l)[3 + col] != "oui":
            print(m.group(1))


def main():
    a = sys.argv[1:]
    if not a or a[0] == "etat":
        state()
    elif a[0] in ("coche", "decoche") and len(a) >= 3:
        ok = True
        for ident in a[2:]:
            ok &= mark(ident, a[1], a[0] == "coche")
        sys.exit(0 if ok else 1)
    elif a[0] == "reste":
        todo(a[1] if len(a) > 1 else "chantier")
    else:
        print("usage : blocs.py etat | coche chantier|relie|tout <id>... | decoche chantier|relie|tout <id>... | reste [chantier|relie]")
        sys.exit(2)


if __name__ == "__main__":
    main()
