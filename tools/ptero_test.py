#!/usr/bin/env python3
import json
import re
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "plugins" / "ghastwars" / "deploy"))

import ptero

NAME = "RustEngine Test"
PORT = 22280
MEMORY = 2048
CPU = 200
DISK = 5000
REFERENCE = "3e40d5a9"
VELOCITY = "37de0f23"
DIST = ROOT / "RustEngine" / "dist"
CREATE = (DIST / "private" / "ParallaxMC-Create.jar", "/plugins/ParallaxMC-Create.jar")
MODES = {
    "bundle": ["ParallaxMC.jar"],
    "split": ["ParallaxMC-Engine.jar", "ParallaxMC-Render.jar", "ParallaxMC-Vertex.jar"],
    "engine": ["ParallaxMC-Engine.jar"],
}
KNOWN = ["RustEngine.jar", "ParallaxMC.jar", "ParallaxMC-Engine.jar", "ParallaxMC-Render.jar", "ParallaxMC-Vertex.jar"]
ALLOWED = [{"uuid": "ade32b9c-bed4-4ad2-8de4-a231b2558f10", "name": "Craftelectron"}]
STARTUP = ("java -Xms256M -XX:MaxRAMPercentage=62 -XX:+UseG1GC -XX:MaxGCPauseMillis=30 -XX:+UseCompactObjectHeaders -XX:CICompilerCount=2 "
           "-XX:ReservedCodeCacheSize=96M -XX:MaxMetaspaceSize=256M -XX:-UsePerfData -XX:+DisableExplicitGC "
           "--enable-native-access=ALL-UNNAMED -Dterminal.jline=false -Dterminal.ansi=true -jar {{SERVER_JARFILE}}")


def server():
    s = ptero.find_server(NAME)
    if not s:
        raise SystemExit("serveur absent, lancer : create")
    return s


def create():
    existing = ptero.find_server(NAME)
    if existing:
        print("existe déjà", existing["identifier"], existing["uuid"])
        return
    allocation, assigned = ptero.ensure_allocation(PORT)
    if assigned:
        raise SystemExit(f"port {PORT} déjà attribué")
    body = {
        "name": NAME,
        "description": "Banc d'essai du moteur physique RustEngine (Rapier/FFM), liste blanche Craftelectron",
        "user": 1,
        "egg": 5,
        "docker_image": "ghcr.io/pterodactyl/yolks:java_25",
        "startup": STARTUP,
        "environment": {"MINECRAFT_VERSION": "latest", "SERVER_JARFILE": "server.jar", "DL_PATH": "", "BUILD_NUMBER": "latest"},
        "limits": {"memory": MEMORY, "swap": 0, "disk": DISK, "io": 500, "cpu": CPU, "oom_disabled": True},
        "feature_limits": {"databases": 0, "allocations": 0, "backups": 0},
        "allocation": {"default": allocation},
        "skip_scripts": True,
        "start_on_completion": False,
    }
    r = ptero.call("POST", "application/servers", json=body)
    if r.status_code >= 300:
        print(r.status_code, r.text[:600])
        r.raise_for_status()
    a = r.json()["attributes"]
    print("créé", a["identifier"], a["uuid"])


def setup():
    ident = server()["identifier"]
    for folder, parent in (("config", "/"), ("plugins", "/"), ("RustEngine", "/plugins")):
        ptero.mkdir(ident, parent, folder)
    print("copie server.jar")
    ptero.upload(ident, "/", "server.jar", ptero.download(REFERENCE, "/server.jar"))
    for path in ("eula.txt", "bukkit.yml", "spigot.yml", "commands.yml", "purpur.yml", "config/paper-world-defaults.yml"):
        ptero.write_file(ident, "/" + path, ptero.read_file(REFERENCE, "/" + path))
        print("copie", path)
        time.sleep(0.4)
    glob = ptero.read_file(REFERENCE, "/config/paper-global.yml").decode()
    glob = re.sub(r"(?m)^(  velocity:\n    enabled: )true", r"\1false", glob)
    ptero.write_file(ident, "/config/paper-global.yml", glob)
    print("paper-global.yml : transfert Velocity désactivé (connexion directe)")
    props = {
        "server-port": PORT, "query.port": PORT, "online-mode": "true", "white-list": "true", "enforce-whitelist": "true",
        "level-type": "minecraft\\:flat", "gamemode": "creative", "force-gamemode": "false", "difficulty": "peaceful",
        "view-distance": 8, "simulation-distance": 6, "spawn-protection": 0, "max-players": 4, "allow-flight": "true",
        "motd": "RustEngine - banc physique", "spawn-monsters": "false", "network-compression-threshold": 256,
        "management-server-enabled": "false", "enable-command-block": "false", "pvp": "false",
    }
    ptero.write_file(ident, "/server.properties", "".join(f"{k}={v}\n" for k, v in props.items()))
    ptero.write_file(ident, "/whitelist.json", json.dumps(ALLOWED, indent=2))
    ptero.write_file(ident, "/ops.json", json.dumps([dict(a, level=4, bypassesPlayerLimit=False) for a in ALLOWED], indent=2))
    print("server.properties, whitelist.json, ops.json écrits (seul", ", ".join(a["name"] for a in ALLOWED) + ")")
    for f in ptero.list_dir(VELOCITY, "/plugins"):
        name = f["attributes"]["name"]
        if name.startswith("ViaVersion") or name.startswith("ViaBackwards"):
            ptero.upload(ident, "/plugins", name, ptero.download(VELOCITY, "/plugins/" + name))
            print("copie", name)


def remote_size(ident, path):
    folder, name = path.rsplit("/", 1)
    for f in ptero.list_dir(ident, folder or "/"):
        a = f["attributes"] if "attributes" in f else f
        if a["name"] == name:
            return a.get("size")
    return None


def push(mode="bundle"):
    ident = server()["identifier"]
    wanted = MODES[mode]
    for name in KNOWN:
        if name in wanted:
            continue
        try:
            if remote_size(ident, "/plugins/" + name) is not None:
                ptero.call("POST", f"client/servers/{ident}/files/delete", json={"root": "/plugins", "files": [name]})
                print("retiré", name)
        except Exception as e:
            print("retrait impossible", name, str(e)[:80])
    for name in wanted:
        push_one(ident, DIST / name, "/plugins/" + name)
    push_one(ident, *CREATE)


def push_one(ident, local, path):
    data = local.read_bytes()
    for attempt in range(5):
        try:
            ptero.write_file(ident, path, data)
        except Exception as e:
            print("écriture échouée", str(e)[:80])
        time.sleep(3)
        try:
            size = remote_size(ident, path)
        except Exception as e:
            size = None
            print("vérification échouée", str(e)[:80])
        if size == len(data):
            print(local.name, "envoyé et vérifié", len(data))
            return
        print("taille sur le serveur", size, "au lieu de", len(data), ", nouvel essai")
        time.sleep(5)
    raise SystemExit("envoi impossible")


def power(signal):
    ident = server()["identifier"]
    r = ptero.call("POST", f"client/servers/{ident}/power", json={"signal": signal})
    print(signal, r.status_code)


def command(text):
    ident = server()["identifier"]
    r = ptero.call("POST", f"client/servers/{ident}/command", json={"command": text})
    print(text, r.status_code)


def logs(n=40):
    ident = server()["identifier"]
    data = ptero.download(ident, "/logs/latest.log").decode(errors="replace").splitlines()
    for line in data[-n:]:
        print(line)


def traces(dest):
    ident = server()["identifier"]
    out = Path(dest)
    out.mkdir(parents=True, exist_ok=True)
    for f in ptero.list_dir(ident, "/plugins/ParallaxMC/traces"):
        name = f["attributes"]["name"] if "attributes" in f else f["name"]
        if name.endswith(".csv"):
            (out / name).write_bytes(ptero.download(ident, "/plugins/ParallaxMC/traces/" + name))
            print(out / name)


def status():
    s = server()
    ident = s["identifier"]
    r = ptero.call("GET", f"client/servers/{ident}/resources").json()["attributes"]
    res = r["resources"]
    print(s["identifier"], s["uuid"], r["current_state"], f"RAM {res['memory_bytes'] >> 20} Mo, CPU {res['cpu_absolute']:.0f} %", f"port {PORT}")


if __name__ == "__main__":
    action = sys.argv[1]
    if action == "create":
        create()
    elif action == "setup":
        setup()
    elif action == "push":
        push(sys.argv[2] if len(sys.argv) > 2 else "bundle")
    elif action in ("start", "stop", "restart", "kill"):
        power(action)
    elif action == "cmd":
        command(" ".join(sys.argv[2:]))
    elif action == "logs":
        logs(int(sys.argv[2]) if len(sys.argv) > 2 else 40)
    elif action == "traces":
        traces(sys.argv[2] if len(sys.argv) > 2 else "traces")
    elif action == "status":
        status()
