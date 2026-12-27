"""Alternate P4/P5 within each round on one Java thread, isolating both native libraries."""
import argparse
import csv
import hashlib
import json
import os
import subprocess
from collections import defaultdict
from math import ceil
from pathlib import Path
from statistics import median

from compare import ROOT, STAGE, TASKS, check_jar

TRIALS = 7


def rust_hash(directory):
    libraries = [p for p in (directory / 'natives').glob('*/*') if p.suffix in ('.dll', '.so', '.dylib')]
    if len(libraries) != 1:
        raise ValueError('Expected one Rust-only library in ' + str(directory))
    return hashlib.sha256(libraries[0].read_bytes()).hexdigest()


def run(old, new, work, rust=()):
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    classes = work / 'classes'
    classes.mkdir(parents=True, exist_ok=True)
    hashes = [check_jar(p) for p in (old, new)] + [rust_hash(p) for p in rust]
    if hashes[0] == hashes[1]:
        raise ValueError('Expected two distinct JARs')
    subprocess.run([jdk / 'javac', '-encoding', 'UTF-8', '-proc:none', '-cp', old, '-d', classes,
                    ROOT / 'tools/p5/NativeBench.java', ROOT / 'tools/p5/PairedBench.java'], check=True)
    for i in range(TRIALS):
        print('Measuring pair', i + 1, flush=True)
        result = subprocess.run([jdk / 'java', '-Xms256m', '-Xmx256m', '-cp', classes, 'PairedBench',
                                 old, new, str(bool(i % 2)).lower(), *rust], check=True, stdout=subprocess.PIPE)
        if [check_jar(p) for p in (old, new)] + [rust_hash(p) for p in rust] != hashes:
            raise ValueError('Input JAR changed during measurement')
        sample = work / f'{i+1:02}.csv'
        sample.write_bytes(result.stdout)
        sample.with_suffix('.sha256').write_text('\n'.join(hashes), encoding='ascii')


def report(work):
    samples = defaultdict(list)
    hashes = None
    counts = {}
    for trial in range(1, TRIALS + 1):
        path = work / f'{trial:02}.csv'
        pair = path.with_suffix('.sha256').read_text(encoding='ascii').splitlines()
        if (len(pair) not in (2, 4) or len(set(pair)) != len(pair) or any(len(h) != 64 for h in pair)
                or hashes is not None and hashes != pair):
            raise ValueError(f'JAR mismatch in {path}')
        hashes = pair
        groups = defaultdict(dict)
        for row in csv.DictReader(path.read_text(encoding='ascii').splitlines()):
            task = row['task']
            index, calls, a, b = (int(row[k]) for k in ('round', 'calls', 'p4', 'p5'))
            if min(calls, a, b) <= 0 or index in groups[task] or counts.setdefault(task, calls) != calls:
                raise ValueError(f'Invalid sample {row} in {path}')
            groups[task][index] = (a / calls, b / calls)
        if set(groups) != TASKS or any(set(r) != set(range(41)) for r in groups.values()):
            raise ValueError(f'Incomplete measurements in {path}')
        add_pairs(samples, groups)
    results = summarize_pairs(samples)
    data = dict(sha256=dict(zip(('reference', 'candidate'), hashes)), unit='ns per batch',
                columns=['p50', 'p95'], warmup=32, samples=41, jvms=TRIALS, results=results)
    if len(hashes) == 4:
        data['rustOnlySha256'] = dict(zip(('reference', 'candidate'), hashes[2:]))
    return data


def add_pairs(samples, groups):
    for task, rounds in groups.items():
        columns = [sorted(column) for column in zip(*rounds.values())]
        samples[task].append([(median(v), v[ceil(.95 * len(v)) - 1]) for v in columns]
                             + [median(b / a for a, b in rounds.values())])


def summarize_pairs(samples):
    results = {}
    for task in sorted(samples):
        rows = samples[task]
        a, b = [[median(v[arm][q] for v in rows) for q in (0, 1)] for arm in (0, 1)]
        results[task] = dict(reference=[round(x, 2) for x in a], candidate=[round(x, 2) for x in b],
                             changePct=[round(100 * (y / x - 1), 2) for x, y in zip(a, b)],
                             pairedChangePct=round(100 * (median(v[2] for v in rows) - 1), 2),
                             fasterMedianRounds=sum(v[1][0] < v[0][0] for v in rows),
                             fasterPairs=sum(v[2] < 1 for v in rows))
    return results


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'p4/tprt-p4.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'tprt-p5.jar')
    cli.add_argument('--rust-only', action='store_true', help='Use matching native libraries built without C')
    cli.add_argument('--old-rust', type=Path, default=STAGE / 'p4/build/p0/interop/rust-only')
    cli.add_argument('--new-rust', type=Path, default=ROOT / 'build/p0/interop/rust-only')
    cli.add_argument('--work', type=Path)
    cli.add_argument('--run', action='store_true')
    args = cli.parse_args()
    args.work = args.work or STAGE / ('paired-rust' if args.rust_only else 'paired')
    if args.run:
        rust = [args.old_rust.resolve(), args.new_rust.resolve()] if args.rust_only else []
        run(args.old.resolve(), args.new.resolve(), args.work, rust)
    data = report(args.work)
    if args.rust_only != ('rustOnlySha256' in data):
        raise ValueError('Report backend does not match command')
    (args.work / 'summary.json').write_text(json.dumps(data, indent=2) + '\n', encoding='utf-8')
    for task, result in data['results'].items():
        print(task, result['changePct'], result['pairedChangePct'], result['fasterPairs'])
