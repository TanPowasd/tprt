"""Check shipped APIs, resources, modifier classes and same-backend winner indices."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import struct
import subprocess
import zipfile

from compare import ROOT, STAGE, check_jar

PUBLIC = ('common.modifier.TprtAllInOneModifier', 'common.modifier.TprtAllInOneModifier$HookBindingPlan',
          'pool.EntityPoolManager')


def class_changes(before, after):
    # All classes, including helper and anonymous classes, must be accounted for across the split.
    root = 'org/mylove/tprt/'
    base = root + 'common/modifier/TprtAllInOneModifier'
    index = base + '$ApiReverseIndex'
    replacement = root + 'common/modifier/HookApiIndex'
    added = {root + path + '.class' for path in
             ('common/modifier/HookBridgeCompiler', 'pool/PoolPolicyCollector', 'pool/PoolTickBatch')}
    a, b = [{p for p in jar.namelist() if p.endswith('.class')} for jar in (before, after)]
    moved = {p for p in a if p.startswith(index)}
    expected = a - moved | {p.replace(index, replacement) for p in moved} | added
    if not moved or expected != b:
        raise ValueError(f'Unaccounted class changes: {sorted(expected ^ b)}')
    changed = {p for p in a & b if before.read(p) != after.read(p)}
    owners = (base, root + 'pool/EntityPoolManager')
    unexpected = {p for p in changed if p.removesuffix('.class').split('$')[0] not in owners}
    if unexpected:
        raise ValueError(f'Unrelated classes changed: {sorted(unexpected)}')
    return dict(original=len(a), release=len(b), identical=len(a & b) - len(changed),
                relocated=sorted(moved), new=sorted(added), changed=sorted(changed))


def check_contents(old, new, jdk):
    with zipfile.ZipFile(old) as a, zipfile.ZipFile(new) as b:
        def kept(jar):
            return {p for p in jar.namelist() if not p.endswith('/') and not p.startswith('natives/')
                    and p != 'META-INF/MANIFEST.MF' and (not p.endswith('.class') or '/Modifiers/' in p)}
        classes = class_changes(a, b)
        entries = kept(a)
        if entries != kept(b):
            raise ValueError(f'Content set changed: {entries ^ kept(b)}')
        for entry in sorted(entries):
            if a.read(entry) != b.read(entry):
                raise ValueError(f'Changed resource or modifier: {entry}')
    for name in PUBLIC:
        outputs = [subprocess.check_output([jdk / 'javap', '-classpath', jar, '-protected', '-s', '-constants',
                                            'org.mylove.tprt.' + name]) for jar in (old, new)]
        if outputs[0] != outputs[1]:
            raise ValueError(f'API change in {name}')
    modifiers = sum(p.endswith('.class') for p in entries)
    return dict(modifierClassFiles=modifiers, resources=len(entries) - modifiers, publicAPIs=PUBLIC, classes=classes)


def replay(args):
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    dest = args.work
    classes = dest / 'classes'
    classes.mkdir(parents=True, exist_ok=True)
    old, new = args.old, args.new
    hashes = [check_jar(jar) for jar in (old, new)]
    if len(set(hashes)) != 2:
        raise ValueError('Expected two different JARs')
    summary = check_contents(old, new, jdk)
    summary['sha256'] = dict(zip(('reference', 'candidate'), hashes))
    subprocess.run([jdk / 'javac', '-encoding', 'UTF-8', '-proc:none', '-cp', old, '-d', classes,
                    ROOT / 'tools/p5/SelectionReplay.java'], check=True)
    summary['routes'] = {}
    baseline = None
    for mode, flags in [('java', 0), ('rust', 8), ('packaged', 15)]:
        runs = []
        for side, jar, rust in [('p4', old, args.old_rust), ('p5', new, args.new_rust)]:
            paths = [classes, rust, jar] if mode == 'rust' else [classes, jar]
            cp = os.pathsep.join(str(p.resolve()) for p in paths)
            data = subprocess.check_output([jdk / 'java', '-Dtprt.forceJavaPool=' + str(flags == 0).lower(),
                                            '-cp', cp, 'SelectionReplay', str(flags)])
            if len(data) != 23 * 512 * 8:
                raise ValueError(f'Incomplete {side} {mode} replay, {len(data)} bytes')
            (dest / f'{side}-{mode}.bin').write_bytes(data)
            runs.append(data)
        a, b = runs
        if a != b:
            pos = next(i for i in range(len(a)) if a[i] != b[i])
            raise ValueError(f'{mode} differs in batch {pos // 8}, operator {pos // 4 % 2}')
        winners = list(struct.iter_unpack('>ii', a))
        if baseline is None:
            baseline = winners
        differences = {key: sum(x[i] != y[i] for x, y in zip(baseline, winners))
                       for i, key in enumerate(('homing', 'priority'))}
        summary['routes'][mode] = dict(flags=flags, batches=len(winners), winnersPerInput=2,
                                       paths=['heap', 'direct'], sha256=hashlib.sha256(a).hexdigest(),
                                       existingDifferencesFromJava=differences)
    if hashes != [check_jar(jar) for jar in (old, new)]:
        raise ValueError('Input JAR changed')
    return summary


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'p4/tprt-p4.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'tprt-p5.jar')
    cli.add_argument('--old-rust', type=Path, default=STAGE / 'p4/build/p0/interop/rust-only')
    cli.add_argument('--new-rust', type=Path, default=ROOT / 'build/p0/interop/rust-only')
    cli.add_argument('--work', type=Path, default=STAGE / 'binary')
    opts = cli.parse_args()
    result = json.dumps(replay(opts), indent=2)
    (opts.work / 'summary.json').write_text(result + '\n', encoding='utf-8')
    print(result)
