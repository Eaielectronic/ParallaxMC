import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CAS = ROOT / "doc" / "collisions-cas.json"
RES = ROOT / "doc" / "collisions-resultats.json"


def main():
    cas = json.loads(CAS.read_text(encoding="utf-8"))
    if not RES.exists():
        print("lancer d'abord : cd ParallaxMCEngine/native && cargo test --release --lib lego::sim::tests::cas_speciaux -- --nocapture")
        return 1
    res = json.loads(RES.read_text(encoding="utf-8"))
    familles = {}
    manquants = []
    for c in cas:
        r = res.get(c["id"])
        if r is None:
            manquants.append(c["id"])
            c["fait"] = False
            continue
        c["fait"] = bool(r["ok"])
        f = familles.setdefault(c["famille"], [0, 0])
        f[1] += 1
        f[0] += c["fait"]
    CAS.write_text(json.dumps(cas, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    largeur = max(len(c["id"]) for c in cas)
    for c in cas:
        r = res.get(c["id"], {"detail": "pas de résultat"})
        marque = "[x]" if c["fait"] else "[ ]"
        print(f"{marque} {c['id']:<{largeur}}  {r['detail'][:150]}")
    print()
    for nom, (ok, n) in sorted(familles.items()):
        print(f"{nom:<28} {ok:>3}/{n}")
    total = sum(c["fait"] for c in cas)
    print(f"\n{total}/{len(cas)} cas cochés")
    if manquants:
        print("sans résultat : " + ", ".join(manquants))
    return 0


if __name__ == "__main__":
    sys.exit(main())
