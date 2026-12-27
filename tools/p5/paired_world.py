"""Pair pure homing queries over one set of Forge entities. Alternate the host JAR across JVMs."""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import zipfile

from compare import STAGE, check_jar
from paired import add_pairs, summarize_pairs
from scene import run

HOSTS = (0, 1, 1, 0)
SIZES = (12, 32, 64, 128, 256, 512)


def report(args):
    jars = (args.old, args.new)
    hashes = [check_jar(p) for p in jars]
    if hashes[0] == hashes[1]:
        raise ValueError('Expected distinct builds')
    # PairedWorld uses the host's mapped bytecode for the caller on both sides.
    with zipfile.ZipFile(args.old) as a, zipfile.ZipFile(args.new) as b:
        for suffix in ('', '$Tracking'):
            entry = f'org/mylove/tprt/compat/Cataclysm/Modifiers/Soul_puncture{suffix}.class'
            if a.read(entry) != b.read(entry):
                raise ValueError(f'Caller changed between versions: {entry}')
    samples = defaultdict(list)
    for i, host in enumerate(HOSTS, 1):
        folder = args.work / f'{i:02}-host-p{4+host}'
        path = folder / 'scene.json'
        if args.run and not (args.resume and path.exists()):
            run(folder, bool(host), jars[host], hashes[host], args.offline, jars[1-host])
        data = json.loads(path.read_bytes())
        if (data['candidate'] != bool(host) or data['warmup'] != 64
                or [data['sha256'], data['other']] != [hashes[host], hashes[1-host]]):
            raise ValueError(f'Wrong build or workload {path}')
        groups = defaultdict(dict)
        for n, row, calls, a, b in data['samples']:
            key = f'homing/{n}'
            if n not in SIZES or calls != 32768 // n or row in groups[key] or min(a, b) <= 0:
                raise ValueError(f'Invalid sample in {path}')
            groups[key][row] = a / calls, b / calls
        if len(groups) != len(SIZES) or any(set(rows) != set(range(121)) for rows in groups.values()):
            raise ValueError(f'Incomplete data in {path}')
        add_pairs(samples, groups)
    return dict(sha256=dict(zip(('reference', 'candidate'), hashes)), unit='ns per call', columns=['p50', 'p95'],
                warmup=64, samples=121, jvms=len(HOSTS), hosts=[f'p{x + 4}' for x in HOSTS],
                results=summarize_pairs(samples))


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'p4/tprt-p4.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'tprt-p5.jar')
    cli.add_argument('--work', type=Path, default=STAGE / 'paired-world')
    cli.add_argument('--run', action='store_true')
    cli.add_argument('--offline', action='store_true')
    cli.add_argument('--resume', action='store_true')
    opts = cli.parse_args()
    info = report(opts)
    (opts.work / 'summary.json').write_text(json.dumps(info, indent=2) + '\n', encoding='utf-8')
    for name, item in info['results'].items():
        print(name, item['changePct'], item['pairedChangePct'], item['fasterPairs'])
