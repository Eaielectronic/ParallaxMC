import re
import sys
import time

import ptero_test as t

TESTS = [
    ("immobile", "-/f60 -20 -/b60 -20"),
    ("monte", "-/u40 -20"),
    ("descend", "-/d40 -20"),
    ("mur_arriere", "B/f60 -20"),
    ("mur_avant", "F/f60 -20"),
    ("mur_cote", "L/f60 -20"),
    ("sprint_mur", "FX/b60 -20"),
    ("diagonale", "FL/f60 -20"),
    ("monte_marche", "F/u40 -20"),
    ("descend_marche", "B/d40 -20"),
    ("tourne", "-/q60 -20"),
    ("tourne_droite", "-/e60 -20"),
    ("tourne_marche", "F/q60 -20"),
    ("tourne_avance", "-/fq60 -20"),
    ("tourne_monte", "-/uq40 -20"),
    ("saute", "J/f40 -20"),
    ("saute_monte", "J/u40 -20"),
]


def ticks(script):
    total = 0
    for tok in script.split():
        m = re.fullmatch(r"[A-Za-z/-]*?(\d+)", tok)
        if m and not tok[0] in "yp!":
            total += int(m.group(1))
    return total


def listing():
    t.command("re list")
    time.sleep(1.5)
    ident = t.server()["identifier"]
    lines = t.ptero.download(ident, "/logs/latest.log").decode(errors="replace").splitlines()
    start = max((i for i, line in enumerate(lines) if "re list" in line), default=0)
    return lines[start:]


def find(blocks):
    for line in reversed(listing()):
        m = re.search(r"#(\d+) .*?, " + str(blocks) + r" blocs,", line)
        if m:
            return int(m.group(1))
    return None


def center(body):
    for line in reversed(listing()):
        m = re.search(r"#" + str(body) + r" .*\((-?[\d.]+), (-?[\d.]+), (-?[\d.]+)\)", line)
        if m:
            return [float(m.group(i)) for i in (1, 2, 3)]
    return None


def run(player, body, speed, only):
    for name, script in TESTS:
        if only and name not in only:
            continue
        t.command(f"re robot {player} prend {speed}")
        time.sleep(1.0)
        c = center(body)
        if c is None:
            print("structure introuvable", body)
            return
        t.command(f"tp {player} {c[0]:.3f} {c[1] + 0.2:.3f} {c[2]:.3f}")
        time.sleep(1.5)
        full = f"y0 p30 !{name} {script}"
        t.command(f"re robot {player} {full}")
        wait = ticks(script) / 20.0 + 1.5
        print(f"{name} : {full} ({wait:.1f} s)", flush=True)
        time.sleep(wait)
    t.command(f"re robot {player} lache")
    print("fini", flush=True)


if __name__ == "__main__":
    args = sys.argv[1:]
    if len(args) < 2:
        print("usage : python3 tools/robot.py <joueur> <structure|48b> [vitesse] [test ...]")
        sys.exit(1)
    body = args[1]
    if body.endswith("b"):
        body = find(int(body[:-1]))
        if body is None:
            print("aucune structure de", args[1][:-1], "blocs")
            sys.exit(1)
        print("structure", body, flush=True)
    run(args[0], int(body), float(args[2]) if len(args) > 2 else 4.0, set(args[3:]))
