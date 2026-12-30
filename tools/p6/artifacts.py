"""Check P5 and P8/P9 release contents, public signatures and the deliberately moved internal classes."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/p0'))
import contracts as c

BASE = ROOT / 'build/p689'
PREFIX = 'org/mylove/tprt/'
MOVED = {
    'Modifiers/re/elegy_of_world_end$IssManaBridge': 'Modifiers/re/ElegyEffects$IssManaBridge',
    'Modifiers/re/what_do_you_do_at_the_end_of_the_world$AnchorSnapshot': 'Modifiers/re/WorldEndAnchor',
    'Modifiers/re/what_do_you_do_at_the_end_of_the_world$SavedSlotDamage': 'Modifiers/re/WorldEndAnchor$SavedSlotDamage',
    'client/SoulArrowVisualClient$Pending': 'client/PendingArrowVisuals$Pending',
    'client/TprtDestinyHud$1': 'client/DestinyHudRenderer$1',
    'compat/Cataclysm/Modifiers/Soul_puncture$Tracking': 'compat/Cataclysm/Modifiers/SoulArrowTracking$Tracking',
    'hooks/curio/TprtCurioEvents$CurioVisitor': 'hooks/curio/CurioDispatch$CurioVisitor',
}


def classes(jar):
    return {n for n in jar.namelist() if n.endswith('.class')}


def check(previous, release):
    reference = c.parse(c.FIXTURE.read_bytes())
    p5 = c.reviewed_reference(reference, c.REVIEWS[:c.REVIEWS.index('p8-projectiles.json')])
    # This historical comparison stops at P6 even after later native work is registered.
    approved = c.reviewed_reference(reference, c.REVIEWS[:c.REVIEWS.index('p9-streams.json') + 1])
    if c.reviewed_reference(reference) != c.inventory(c.working()):
        raise ValueError('Run P0 to diagnose an unreviewed source change')
    for key in p5.keys() - {'implementation'}:
        if approved[key] != p5[key]:
            raise ValueError(f'Unapproved scope {key}')
    code = approved['implementation']
    old = p5['implementation']
    added = {PREFIX + k[:-5] for k in code.keys() - old.keys() if k.endswith('.java')}
    owners = {PREFIX + k[:-5] for k in code.keys() & old.keys() if k.endswith('.java') and code[k] != old[k]}
    moved = {PREFIX + k + '.class': PREFIX + v + '.class' for k, v in MOVED.items()}
    new = ({k + '.class' for k in added} | set(moved.values())
           | {PREFIX + 'compat/Cataclysm/Modifiers/SoulArrowTracking$Guidance.class'})
    with zipfile.ZipFile(previous) as a, zipfile.ZipFile(release) as b:
        for jar in (a, b):
            names = jar.namelist()
            if jar.testzip() or len(names) != len(set(names)) or any(
                    k.startswith(('org/mylove/tprt/p0/', 'p0/', 'p6/', 'net/minecraft/', 'net/minecraftforge/')) for k in names):
                raise ValueError(f'Invalid archive or included test classes: {jar.filename}')
        x, y = classes(a), classes(b)
        if x - y != moved.keys() or y - x != new:
            raise ValueError(f'Unreviewed class changes {sorted((x-y) ^ moved.keys())}, {sorted((y-x) ^ new)}')
        changed = {k for k in x & y if a.read(k) != b.read(k)}
        if {k[:-6].split('$')[0] for k in changed} != owners:
            raise ValueError(f'Class changes do not match reviewed owners {sorted(changed)}')
        def resources(z):
            return {k for k in z.namelist() if not k.endswith(('/', '.class')) and k != 'META-INF/MANIFEST.MF'}
        assets = resources(a)
        if assets != resources(b):
            raise ValueError('Resource list changed')
        for k in assets:
            if a.read(k) != b.read(k):
                raise ValueError(f'Changed resource or native library {k}')
        def manifest(z):
            return re.sub(rb'Implementation-Timestamp: [^\r\n]+', b'',
                          z.read('META-INF/MANIFEST.MF'))
        if manifest(a) != manifest(b):
            raise ValueError('Unexpected manifest change')

    # Compare all retained classes owned by the edited sources, including HUD records and nested interfaces.
    # The private PlayerState has a new internal field type, with no public/protected field change.
    probes = sorted(k[:-6].replace('/', '.') for k in x & y if k[:-6].split('$')[0] in owners)
    javap = Path(os.environ['JAVA_HOME']) / 'bin/javap'
    apis = [subprocess.check_output([javap, '-classpath', jar, '-protected', '-s', '-constants', *probes])
            for jar in (previous, release)]
    if apis[0] != apis[1]:
        raise ValueError('A public or protected signature changed')
    return dict(sha256={label: hashlib.sha256(p.read_bytes()).hexdigest()
                        for label, p in (('p5', previous), ('candidate', release))},
                p5Classes=len(x), candidateClasses=len(y), identicalClasses=len(x & y - changed),
                changedClasses=sorted(changed), moved=moved, added=sorted(new), checkedAPIs=probes,
                identicalResourcesAndNatives=len(assets))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--old', type=Path, default=BASE / 'base/p5.jar')
    parser.add_argument('--new', type=Path, default=BASE / 'release/tprt-1.0.4.6.jar')
    parser.add_argument('--report', type=Path, default=BASE / 'artifacts.json')
    args = parser.parse_args()
    result = check(args.old, args.new)
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print('Verified', len(result['checkedAPIs']), 'signatures and', result['identicalResourcesAndNatives'],
          'unchanged resources and native libraries')
