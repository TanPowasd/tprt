"""Measure already-registered pool events including JNI and a pure Java control."""
import argparse
from collections import defaultdict
import csv
import json
import os
from pathlib import Path
import subprocess
import sys
from statistics import median

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/p5'))
from compare import check_jar
from paired import add_pairs, summarize_pairs

STAGE = ROOT / 'build/p7'
TASKS = {'damage', 'guard', 'token', 'heal', 'absent-heal', 'read'}
TASKS.update('aim/' + str(n) for n in (12, 32, 64, 256, 512))
JVM_COUNT = 6
CALLS = 4096


def report(jars, out, run):
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    hashes = [check_jar(p) for p in jars]
    if len(set(hashes)) != 2:
        raise ValueError('Two different jars required')
    if run:
        out.mkdir(parents=True, exist_ok=True)
        subprocess.run([jdk / 'javac', '-proc:none', '-encoding', 'UTF-8', '-cp', jars[0],
                        '-d', out, ROOT / 'tools/p7/EventBench.java'], check=True)
    samples, java = defaultdict(list), defaultdict(list)
    checks = None
    for trial in range(JVM_COUNT):
        raw = out / f'{trial}.csv'
        stamp = raw.with_suffix('.json')
        if run:
            result = subprocess.check_output([jdk / 'java', '-Xms256m', '-Xmx256m', '-cp', out,
                                              'EventBench', *jars, str(trial)])
            raw.write_bytes(result)
            stamp.write_text(json.dumps(hashes), encoding='utf8')
        if json.loads(stamp.read_bytes()) != hashes:
            raise ValueError(f'Wrong inputs in {stamp}')
        groups = defaultdict(dict)
        points = defaultdict(list)
        observed = {}
        for row in csv.DictReader(raw.read_text('ascii').splitlines()):
            key, i = row['task'], int(row['round'])
            calls = 32768 // int(key.split('/')[1]) if key.startswith('aim/') else CALLS
            a, b, j = (int(row[tag]) / calls for tag in ('p6', 'p7', 'java'))
            if i in groups[key] or min(a, b, j) <= 0:
                raise ValueError(f'Invalid samples at {key} {i}')
            groups[key][i] = a, b
            observed[key, i] = int(row['control'])
            points[key].append(j)
        if set(groups) != TASKS or any(set(rows) != set(range(61)) for rows in groups.values()):
            raise ValueError(f'Incomplete {raw}')
        if checks is not None and observed != checks:
            raise ValueError(f'Different workload in {raw}')
        checks = observed
        add_pairs(samples, groups)
        for key, series in points.items():
            java[key].append(median(series))
    if hashes != [check_jar(p) for p in jars]:
        raise ValueError('Inputs changed')
    info = summarize_pairs(samples)
    for key, v in java.items():
        info[key]['javaP50'] = round(median(v), 2)
    return dict(jars=hashes, unit='ns/event or query with coordinate packing', jvms=JVM_COUNT,
                eventCalls=CALLS, queryCalls='floor(32768 / n)', warmup=40, rounds=61,
                columns=['p50', 'p95'], results=info)


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'base/p6.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'release/tprt-1.0.4.6.jar')
    cli.add_argument('--work', type=Path, default=STAGE / 'events')
    cli.add_argument('--run', action='store_true')
    args = cli.parse_args()
    result = report((args.old, args.new), args.work, args.run)
    (args.work / 'summary.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    for task, info in result['results'].items():
        print(task, info)
