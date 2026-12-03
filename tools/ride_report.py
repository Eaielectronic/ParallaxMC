import math
import re
import sys
from collections import Counter

KV = re.compile(r"(\w+)=(\S+)")


def vec(s):
    return [float(x) for x in s.split(",")]


def stats(xs):
    if not xs:
        return "aucune donnée"
    s = sorted(xs)
    n = len(s)
    p = lambda q: s[min(n - 1, int(q * n))]
    return f"n={n} moy={sum(s) / n:.2f} méd={p(0.5):.2f} p95={p(0.95):.2f} max={s[-1]:.2f}"


def parse(path, who):
    rows = []
    for raw in open(path, encoding="utf-8", errors="replace"):
        line = raw.rstrip("\n")
        if " | " in line and line.startswith("C recv="):
            head, line = line.split(" | ", 1)
            m = re.search(r"p=(\S+)", head)
            if who and m and m.group(1) != who:
                continue
        kind = line.split(" ", 1)[0]
        if kind in ("RT", "FR", "NET", "FLAG", "PK", "EX", "MV", "AUTO"):
            rows.append((kind, dict(KV.findall(line)), line))
    return rows


def intervals(ts):
    return [b - a for a, b in zip(ts, ts[1:])]


def smooth_residual(points, half):
    out = []
    for i in range(half, len(points) - half):
        win = points[i - half:i + half + 1]
        avg = [sum(p[k] for p in win) / len(win) for k in range(3)]
        out.append(math.dist(points[i], avg))
    return out


def report(rows):
    rt = [r[1] for r in rows if r[0] == "RT"]
    fr = [r[1] for r in rows if r[0] == "FR"]
    net = [r[1] for r in rows if r[0] == "NET"]
    print(f"Lignes : RT {len(rt)} ticks, FR {len(fr)} images, NET {len(net)} paquets")
    if not rt:
        print("Aucune ligne RT : pas de structure près du joueur pendant le journal, ou mod < 1.3.0.")
        return

    print("\n== 1. Cadence réseau (arrivée côté client, ms entre deux paquets) ==")
    mv = [float(n["t"]) for n in net if n["k"] in ("mv", "sync", "tp")]
    ex = [float(n["t"]) for n in net if n["k"] == "ex"]
    pk = [float(n["t"]) for n in net if n["k"] == "pk"]
    for name, ts in (("déplacements de la structure", mv), ("poussées (explosion)", ex), ("décalages joueur (position)", pk)):
        iv = intervals(ts)
        bunched = sum(1 for d in iv if d < 10)
        holes = sum(1 for d in iv if d > 80)
        print(f"  {name} : {stats(iv)} | groupés (<10 ms) {bunched} | trous (>80 ms) {holes}")

    print("\n== 2. Paquets par tick client ==")
    ticks_t = [float(r["t"]) for r in rt]
    for name, ts in (("structure", mv), ("poussées", ex)):
        c = Counter()
        j = 0
        for a, b in zip(ticks_t, ticks_t[1:]):
            k = 0
            while j < len(ts) and ts[j] < a:
                j += 1
            while j < len(ts) and ts[j] < b:
                k += 1
                j += 1
            c[min(k, 3)] += 1
        total = sum(c.values()) or 1
        print(f"  {name} : " + " ".join(f"{k if k < 3 else '3+'}→{100 * c[k] / total:.0f}%" for k in range(4)))
    iv = intervals(ticks_t)
    print(f"  durée des ticks client (ms) : {stats(iv)}")

    print("\n== 3. Dérive du joueur dans le repère de la structure (sans touche, au sol) ==")
    still, moving = [], []
    events = []
    prev = None
    for r in rt:
        if prev and prev["root"] == r["root"]:
            a, b = vec(prev["loc"]), vec(r["loc"])
            dh = math.hypot(b[0] - a[0], b[2] - a[2])
            dy = b[1] - a[1]
            idle = r["keys"] == "-" and prev["keys"] == "-"
            if idle and r["g"] == "1" and prev["g"] == "1":
                still.append(dh * 1000)
            elif r["keys"] != "-":
                moving.append(dh * 20)
            if idle and dh > 0.25:
                events.append((r["n"], f"éjection horizontale {dh:.2f} bloc en un tick sans touche"))
            if prev["sup"] != "-1" and r["sup"] == "-1" and r["g"] == "0" and "J" not in r["keys"] and dy < -0.05:
                events.append((r["n"], f"appui perdu sans saut (dy {dy:.3f}, touches {r['keys']}, collision h {r['hc']})"))
            ov, depth = r["ov"].split(":")
            if int(ov) > 0 and float(depth) > 1e-4:
                events.append((r["n"], f"{ov} boîte(s) dans le joueur, {float(depth) * 1000:.1f} mm (ignorées par le client)"))
        prev = r
    print(f"  immobile, dérive par tick (mm) : {stats(still)}")
    print(f"  en marchant, vitesse relative (blocs/s) : {stats(moving)}")

    print("\n== 4. Ce que l'œil voit (par image) ==")
    keys_at = []
    for r in rt:
        keys_at.append((float(r["t"]), r["keys"]))
    idle_pts, world_pts = [], []
    k = 0
    for f in fr:
        t = float(f["t"])
        while k + 1 < len(keys_at) and keys_at[k + 1][0] <= t:
            k += 1
        if keys_at and keys_at[k][1] == "-":
            idle_pts.append(vec(f["cam"]))
            c, rr = vec(f["cam"]), vec(f["rr"])
            world_pts.append([c[i] + rr[i] for i in range(3)])
    shake = [x * 1000 for x in smooth_residual(idle_pts, 4)]
    print(f"  tremblement de la plateforme vue par la caméra, immobile (mm) : {stats(shake)}")
    jerk = [x * 1000 for x in smooth_residual(world_pts, 4)]
    print(f"  à-coups de la caméra dans le monde, immobile (mm) : {stats(jerk)}")
    dts = [float(f["dt"]) for f in fr if float(f["dt"]) > 0]
    print(f"  temps d'image (ms) : {stats(dts)}")

    print("\n== 5. Corrections et boîtes ignorées ==")
    pks = Counter(r[1].get("src", "?") for r in rows if r[0] == "PK")
    print(f"  paquets de position reçus : {dict(pks) or 'aucun'}")
    ign = [int(r[1].get("ign", 0)) for r in rows if r[0] == "MV"]
    print(f"  mouvements avec boîte ignorée (déjà dans le joueur) : {sum(1 for x in ign if x)} sur {len(ign)}")

    autos = Counter(r[1].get("what") for r in rows if r[0] == "AUTO")
    print("\n== 6. Détections du mod ==")
    print(f"  {dict(autos) or 'aucune'}")
    print("\n== 7. Événements ==")
    last_n = "?"
    flags = []
    for kind, kv, line in rows:
        if kind == "RT":
            last_n = kv["n"]
        elif kind == "AUTO":
            flags.append((kv.get("n", last_n), "AUTO " + kv.get("what", "?") + " : " + kv.get("detail", "").replace("_", " ")))
        elif kind == "FLAG":
            flags.append((last_n, "repère J" + (" " + kv.get("note", "") if kv.get("note") else "")))
    allev = sorted(events + flags, key=lambda e: int(e[0]) if e[0].isdigit() else 0)
    for n, text in allev[:200]:
        print(f"  tick {n} : {text}")
    if not allev:
        print("  aucun")


def main():
    if len(sys.argv) < 2:
        print("usage : python3 tools/ride_report.py <diag-client.log> [joueur]")
        sys.exit(1)
    report(parse(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None))


if __name__ == "__main__":
    main()
