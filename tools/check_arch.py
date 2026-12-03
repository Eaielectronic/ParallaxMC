import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RULES = {
    'ParallaxMCAPI/src/com/parallaxmc/api': ['com.parallaxmc.engine', 'com.parallaxmc.render', 'com.parallaxmc.vertex', 'com.parallaxmc.create', 'net.minecraft', 'org.bukkit.craftbukkit'],
    'ParallaxMCEngine/src/com/parallaxmc/engine': ['com.parallaxmc.render', 'com.parallaxmc.vertex', 'com.parallaxmc.create'],
    'ParallaxMCRender/src/com/parallaxmc/render': ['com.parallaxmc.vertex', 'com.parallaxmc.create'],
    'ParallaxMCVertex/src/com/parallaxmc/vertex': ['com.parallaxmc.render', 'com.parallaxmc.create'],
    'extensions/hover': ['com.parallaxmc.engine', 'com.parallaxmc.render', 'com.parallaxmc.vertex', 'com.parallaxmc.create', 'net.minecraft', 'org.bukkit.craftbukkit'],
}
VOLATILE = re.compile(r'Clientbound\w+Packet|SynchedEntityData|EntityDataAccessor|getDeclaredField|setAccessible|privateLookupIn|findVarHandle|PalettedContainer')


def java(base):
    for d, _, fs in os.walk(os.path.join(ROOT, base)):
        for f in fs:
            if f.endswith('.java'):
                yield os.path.join(d, f)


bad = 0
for base, banned in RULES.items():
    for p in java(base):
        text = open(p, encoding='utf-8').read()
        for b in banned:
            if b + '.' in text:
                print('dependency', os.path.relpath(p, ROOT), '->', b)
                bad += 1
volatile = 0
for base in ('ParallaxMCEngine/src/com/parallaxmc/engine', 'ParallaxMCRender/src/com/parallaxmc/render', 'ParallaxMCVertex/src/com/parallaxmc/vertex'):
    for p in java(base):
        if '/nms/' in p:
            continue
        for n, line in enumerate(open(p, encoding='utf-8'), 1):
            if VOLATILE.search(line):
                volatile += 1
                if '-v' in sys.argv:
                    print('nms', os.path.relpath(p, ROOT) + ':' + str(n), line.strip()[:120])
LIMIT = 800
SOURCES = ('ParallaxMCAPI', 'ParallaxMCEngine', 'ParallaxMCRender', 'ParallaxMCVertex', 'ParallaxMC', 'extensions')
COMMENT = re.compile(r'^\s*(//|/\*)')
style = 0
for top in SOURCES:
    for d, dirs, fs in os.walk(os.path.join(ROOT, top)):
        dirs[:] = [x for x in dirs if x not in ('target', 'build', 'out')]
        for f in fs:
            if not f.endswith(('.java', '.rs')):
                continue
            p = os.path.join(d, f)
            lines = open(p, encoding='utf-8').read().split('\n')
            if len(lines) > LIMIT:
                print('size', os.path.relpath(p, ROOT), len(lines))
                style += 1
            for n, line in enumerate(lines, 1):
                if COMMENT.match(line):
                    print('comment', os.path.relpath(p, ROOT) + ':' + str(n))
                    style += 1
GUARDED = 'px|py|pz|qx|qy|qz|qw|lx|ly|lz|ax|ay|az|hasInfo|state|sleepTicks|solid|solidPos|solidVoxel|solidStates|prevSolidPos|solidChanged|plot'
STRUCT_VAR = re.compile(r'\bStructure\s+(\w+)')
writes = 0
for top in SOURCES:
    for d, dirs, fs in os.walk(os.path.join(ROOT, top)):
        dirs[:] = [x for x in dirs if x not in ('target', 'build', 'out')]
        for f in fs:
            if not f.endswith('.java') or f == 'Structure.java':
                continue
            p = os.path.join(d, f)
            text = open(p, encoding='utf-8').read()
            names = set(STRUCT_VAR.findall(text))
            if not names:
                continue
            write = re.compile(r'\b(' + '|'.join(names) + r')\.(' + GUARDED + r')\s*(=[^=]|\+=|-=|\*=|/=|\+\+|--)|(\+\+|--)\s*\b(' + '|'.join(names) + r')\.(' + GUARDED + r')\b')
            for n, line in enumerate(text.split('\n'), 1):
                if write.search(line):
                    print('structure-write', os.path.relpath(p, ROOT) + ':' + str(n), line.strip()[:120])
                    writes += 1
bad += writes
bad += style
print('architecture:', 'OK' if bad == 0 else str(bad) + ' violation(s)', '| version-sensitive calls outside nms packages:', volatile)
sys.exit(1 if bad else 0)
