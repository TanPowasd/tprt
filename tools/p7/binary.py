"""Check P6/P7 release content and compare old and new execution on each backend independently."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/p5'))
from compare import check_jar
from paired import rust_hash

STAGE = ROOT / 'build/p7'
OWNER = 'org.mylove.tprt.pool.EntityPoolManager'
MANIFEST = 'META-INF/MANIFEST.MF'


def digest(data):
    return hashlib.sha256(data).hexdigest()


def check_content(old, new, jdk):
    with zipfile.ZipFile(old) as a, zipfile.ZipFile(new) as b:
        names = sorted(a.namelist())
        if len(names) != len(set(names)) or names != sorted(b.namelist()):
            raise ValueError('Archive entries changed or duplicated')
        if any(n.startswith(('org/mylove/tprt/p0/', 'p0/', 'p6/', 'p7/', 'net/minecraft/')) for n in names):
            raise ValueError('Test classes or data in release')
        changed = [n for n in names if a.read(n) != b.read(n)]
        libs = [n for n in names if n.startswith('natives/') and not n.endswith('/')]
        if len(libs) != 1 or libs[0] not in changed:
            raise ValueError('Expected one updated native library')
        owner = OWNER.replace('.', '/') + '.class'
        extra = set(changed) - {owner, libs[0], MANIFEST}
        if extra:
            raise ValueError(f'Unexpected changes: {sorted(extra)}')
        if len({re.sub(rb'Implementation-Timestamp: [^\r\n]+', b'', z.read(MANIFEST)) for z in (a, b)}) != 1:
            raise ValueError('Manifest changed')
        signatures = [subprocess.check_output([jdk / 'javap', '-classpath', jar, '-protected', '-constants', '-s', OWNER])
                      for jar in (old, new)]
        if signatures[0] != signatures[1]:
            raise ValueError('Pool manager API changed')
        classes = [name for name in names if name.endswith('.class')]
        return dict(classCount=len(classes), identicalClasses=len(set(classes) - set(changed)),
                    identicalResources=len([n for n in names if not n.endswith(('.class', '/')) and
                                             n not in libs and n != MANIFEST]),
                    library=libs[0], libraryHashes=[digest(z.read(libs[0])) for z in (a, b)],
                    changed=changed, signatureMatch=OWNER)


def replay(args):
    jars, rust = [args.old, args.new], [args.old_rust, args.new_rust]
    dest = args.work
    classes = dest / 'classes'
    classes.mkdir(parents=True, exist_ok=True)
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    hashes = [check_jar(jar) for jar in jars]
    pure = [rust_hash(path) for path in rust]
    if len(set(hashes + pure)) != 4:
        raise ValueError('Expected distinct binary inputs')
    result = dict(jars=hashes, rustOnly=pure, artifacts=check_content(*jars, jdk), routes={})
    subprocess.run([jdk / 'javac', '-encoding', 'UTF-8', '-proc:none', '-cp', jars[0], '-d', classes,
                    ROOT / 'tools/p5/SelectionReplay.java', ROOT / 'tools/p7/NativeReplay.java'], check=True)
    for test, driver, count in [('p5', 'SelectionReplay', 11776), ('aim', 'NativeReplay', 65536),
                                ('wide', 'NativeReplay', 262144), ('pools', 'NativeReplay', 65536)]:
        java = None
        for mode, flags in [('java', 0), ('rust', 8), ('packaged', 15)]:
            runs = []
            for i, name in enumerate(('p6', 'p7')):
                entries = [classes, rust[i], jars[i]] if flags == 8 else [classes, jars[i]]
                cp = os.pathsep.join(str(p.resolve()) for p in entries)
                data = subprocess.check_output([jdk / 'java', '-Xmx384m', '-Dtprt.forceJavaPool=' + str(not flags).lower(),
                                                '-cp', cp, driver, str(flags), test])
                if not data or (test == 'p5' and len(data) != count * 8
                                or test in ('aim', 'wide') and len(data) != count * 4
                                or test == 'pools' and len(data) < count * 12):
                    raise ValueError(f'Truncated {name} {test} {mode} replay')
                (dest / f'{name}-{test}-{mode}.bin').write_bytes(data)
                runs.append(data)
            a, b = runs
            if a != b:
                byte = next((i for i, (x, y) in enumerate(zip(a, b)) if x != y), min(len(a), len(b)))
                raise ValueError(f'{test} {mode} differs at byte {byte}')
            if java is None:
                java = a
            info = dict(flags=flags, batchesOrOperations=count, bytes=len(a), sha256=digest(a))
            if test != 'pools':
                fmt = '>ii' if test == 'p5' else '>i'
                pairs = list(zip(struct.iter_unpack(fmt, java), struct.iter_unpack(fmt, a)))
                info['existingHomingDifferencesFromJava'] = sum(earlier[0] != native[0] for earlier, native in pairs)
            result['routes'][test + '-' + mode] = info
            print(test, mode, count, len(a), 'bytes match', flush=True)
    if hashes != [check_jar(p) for p in jars] or pure != [rust_hash(p) for p in rust]:
        raise ValueError('Artifacts changed during replay')
    return result


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'base/p6.jar')
    cli.add_argument('--old-rust', type=Path, default=STAGE / 'base/rust-only')
    cli.add_argument('--new', type=Path, default=STAGE / 'release/tprt-1.0.4.6.jar')
    cli.add_argument('--new-rust', type=Path, default=STAGE / 'release/rust-only')
    cli.add_argument('--work', type=Path, default=STAGE / 'binary')
    opts = cli.parse_args()
    summary = replay(opts)
    (opts.work / 'summary.json').write_text(json.dumps(summary, indent=2) + '\n', encoding='utf8')
