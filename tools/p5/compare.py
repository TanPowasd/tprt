"""Alternate two real distribution JARs in separate JVMs, keeping the control repeat for drift."""
import argparse
import csv
import hashlib
import json
import os
from collections import defaultdict
from math import ceil
from pathlib import Path
from statistics import median
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[2]
STAGE = ROOT / 'build/p5'
ARMS = ('reference', 'repeat', 'candidate')
ORDERS = ((0, 1, 2), (2, 1, 0), (0, 2, 1), (2, 0, 1), (1, 2, 0), (1, 0, 2), (2, 1, 0))
TASKS = {f'{mode}/{n}' for mode in ('absent', 'settle') for n in (1, 32, 256, 2048)}
TASKS.update(f'{task}-{path}-{density}/{n}' for task in ('soul', 'priority')
             for n in ((12 if task == 'soul' else 16), 64, 512, 2048)
             for path in ('score', 'pack') for density in ('sparse', 'mixed', 'dense'))
TASKS.update(f'soul-{path}-mixed/{n}' for path in ('score', 'pack') for n in (127, 128, 129))


def check_jar(jar):
    with zipfile.ZipFile(jar) as z:
        if z.testzip() or not any(name.startswith('natives/') and not name.endswith('/') for name in z.namelist()):
            raise ValueError(f'No usable native JAR at {jar}')
    return hashlib.sha256(jar.read_bytes()).hexdigest()


def run(old, new, work):
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    classes = work / 'classes'
    classes.mkdir(parents=True, exist_ok=True)
    hashes = [check_jar(p) for p in (old, new)]
    if hashes[0] == hashes[1]:
        raise ValueError('Expected two distinct JARs')
    subprocess.run([jdk / 'javac', '-proc:none', '-encoding', 'UTF-8', '-cp', old, '-d', classes,
                    ROOT / 'tools/p5/NativeBench.java'], check=True)
    for group, order in enumerate(ORDERS, 1):
        for arm in order:
            label = f'{group:02}-{ARMS[arm]}'
            jar = new if arm == 2 else old
            if check_jar(jar) != hashes[int(arm == 2)]:
                raise ValueError('Input JAR changed during measurement')
            print('Running', label, flush=True)
            cp = os.pathsep.join((str(classes), str(jar)))
            result = subprocess.run([jdk / 'java', '-Xms256m', '-Xmx256m', '-cp', cp, 'NativeBench'],
                                    stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
            if result.returncode or 'flags=15' not in result.stderr.splitlines():
                raise RuntimeError(f'{label} requires the packaged x86-64 C/AVX2/FMA and direct-buffer paths. {result.stderr}')
            (work / (label + '.csv')).write_text(result.stdout, encoding='ascii')
            (work / (label + '.sha256')).write_text(hashes[int(arm == 2)], encoding='ascii')


def read(file):
    groups = defaultdict(dict)
    for item in csv.DictReader(file.read_text(encoding='ascii').splitlines()):
        key = item['path'] + '/' + item['n']
        count, ns, index = (int(item[k]) for k in ('calls', 'ns', 'round'))
        if count <= 0 or ns <= 0 or index in groups[key]:
            raise ValueError(f'Invalid sample in {file} {item}')
        groups[key][index] = (ns / count, count, int(item['observed']))
    if set(groups) != TASKS or any(set(rows) != set(range(41)) for rows in groups.values()):
        raise ValueError(f'Incomplete measurements in {file}')
    observed = {k: {i: v[1:] for i, v in rows.items()} for k, rows in groups.items()}
    timings = {}
    for k, rows in groups.items():
        values = sorted(row[0] for row in rows.values())
        timings[k] = [round(median(values), 2), round(values[ceil(.95 * len(values)) - 1], 2)]
    return timings, observed


def report(work):
    runs = []
    hashes = {}
    first = None
    for i, order in enumerate(ORDERS, 1):
        trial = {}
        for a in order:
            arm = ARMS[a]
            file = work / f'{i:02}-{arm}.csv'
            sha = file.with_suffix('.sha256').read_text(encoding='ascii')
            version = 'candidate' if a == 2 else 'reference'
            if len(sha) != 64 or hashes.setdefault(version, sha) != sha:
                raise ValueError(f'JAR mismatch in {file}')
            trial[arm], outputs = read(file)
            if first is None:
                first = outputs
            if outputs != first:
                raise ValueError(f'Sample result or batch count differs for {file}')
        runs.append(trial)
    if hashes['candidate'] == hashes['reference']:
        raise ValueError('Expected distinct artifacts')
    return dict(sha256=hashes, unit='ns per batch', columns=['p50', 'p95'], warmup=32, samples=41,
                jvms=len(runs)*3, trials=[[ARMS[a] for a in order] for order in ORDERS],
                results=summarize(runs, TASKS))


def summarize(runs, tasks):
    summary = {}
    for key in sorted(tasks):
        rows = [[t[name][key] for name in ARMS] for t in runs]
        control, repeat, candidate = [[median(r[a][q] for r in rows) for q in (0, 1)] for a in range(3)]
        drift = max(abs(r[1][1] / r[0][1] - 1) for r in rows)
        delta = [candidate[q] / control[q] - 1 for q in (0, 1)]
        summary[key] = dict(reference=control, repeat=repeat, candidate=candidate,
                            changePct=[round(100 * v, 2) for v in delta],
                            repeatP95DriftPct=round(drift * 100, 2),
                            fasterMedianRounds=sum(r[2][0] < r[0][0] for r in rows),
                            needsReview=delta[1] > max(.03, drift))
    return summary


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--run', action='store_true')
    parser.add_argument('--old', type=Path, default=STAGE / 'p4/tprt-p4.jar')
    parser.add_argument('--new', type=Path, default=STAGE / 'tprt-p5.jar')
    parser.add_argument('--work', type=Path, default=STAGE / 'runs')
    args = parser.parse_args()
    if args.run:
        run(args.old.resolve(), args.new.resolve(), args.work)
    data = report(args.work)
    (args.work / 'summary.json').write_text(json.dumps(data, indent=2) + '\n', encoding='utf-8')
    for name, row in data['results'].items():
        print(name, row['changePct'], 'REVIEW' if row['needsReview'] else '')
