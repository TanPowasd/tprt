"""Run opt-in server-thread P5 measurements under Forge with the packaged mod, per isolated JVM."""
import argparse
from collections import defaultdict
import json
from math import ceil
import os
from pathlib import Path
import re
from statistics import median
import subprocess

from compare import ARMS, ORDERS, ROOT, STAGE, check_jar, summarize

TRIALS = ORDERS[:5]
TASKS = {f'homing/{n}' for n in (12, 32, 64, 128, 256, 512)}
TASKS.update(f'{task}/{n}' for n in (32, 256) for task in ('idle', 'drain'))


def run(folder, candidate, jar, digest, offline, sibling=None):
    folder.mkdir(parents=True, exist_ok=True)
    dest = folder / 'scene.json'
    dest.unlink(missing_ok=True)
    cmd = [ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew'), '--console=plain',
           '-I', 'tools/p5/packed.gradle', '-I', 'tools/p5/scene.gradle', f'-Pp5Jar={jar.resolve()}',
           f'-Pp5Candidate={str(candidate).lower()}', 'p0Diagnostics']
    if sibling:
        cmd.append(f'-Pp5Other={sibling.resolve()}')
    if offline:
        cmd.append('--offline')
    print('Measuring', folder.name, flush=True)
    log = folder / 'gradle.log'
    with log.open('wb') as output:
        result = subprocess.run(cmd, cwd=ROOT, stdout=output, stderr=subprocess.STDOUT)
    text = log.read_text(encoding='utf-8', errors='replace')
    if (result.returncode or 'P5 release input' not in text or 'BUILD SUCCESSFUL' not in text
            or 'failed!' in text or not re.search(r'All \d+ required tests passed', text)
            or check_jar(jar) != digest):
        raise RuntimeError(f'Failed or incomplete run in {log}')
    data = json.loads((STAGE / 'scene.json').read_bytes())
    if sibling:
        data["other"] = check_jar(sibling)
    dest.write_text(json.dumps(dict(data, sha256=digest)), encoding='utf-8')


def read(path, candidate, digest):
    data = json.loads(path.read_bytes())
    if (data['candidate'] != candidate or data['sha256'] != digest
            or data['warmup'] != 48 or data['drains'] != [132096, 132096]):
        raise ValueError(f'Wrong JAR or event count in {path}')
    groups = defaultdict(dict)
    for sample in data['samples']:
        key = sample['task']
        row = sample['round']
        count = sample['calls']
        task, size = key.split('/')
        expected = {'homing': 16384, 'idle': 8192, 'drain': 1024}[task] // int(size)
        if row in groups[key] or count != expected or sample['ns'] <= 0 or sample['bytes'] < 0:
            raise ValueError(f'Bad sample {sample} in {path}')
        groups[key][row] = (sample['ns'] / count, sample['bytes'] / count)
    if set(groups) != TASKS or any(set(rows) != set(range(81)) for rows in groups.values()):
        raise ValueError(f'Unexpected measurements in {path}')
    out = {}
    for key, rows in groups.items():
        ns = sorted(r[0] for r in rows.values())
        out[key] = [round(median(ns), 2), round(ns[ceil(.95 * len(ns)) - 1], 2),
                    round(median(r[1] for r in rows.values()), 2)]
    return out


def report(args):
    reference, candidate = check_jar(args.old), check_jar(args.new)
    if reference == candidate:
        raise ValueError('Expected two distinct JARs')
    runs = []
    for group, order in enumerate(TRIALS, 1):
        trial = {}
        for i in order:
            arm = ARMS[i]
            folder = args.work / f'{group:02}-{arm}'
            doc = folder / 'scene.json'
            jar, digest = (args.new, candidate) if i == 2 else (args.old, reference)
            if args.run and not (args.resume and doc.is_file()):
                run(folder, i == 2, jar, digest, args.offline)
            trial[arm] = read(doc, i == 2, digest)
        runs.append(trial)
    results = summarize(runs, TASKS)
    for key in results:
        results[key]['javaBytes'] = {arm: median(trial[arm][key][2] for trial in runs) for arm in ARMS}
    return dict(sha256=dict(reference=reference, candidate=candidate), unit='ns per call', columns=['p50', 'p95'],
                warmup=48, samples=81, jvms=len(TRIALS)*3, trials=[[ARMS[i] for i in row] for row in TRIALS],
                results=results)


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--old', type=Path, default=STAGE / 'p4/tprt-p4.jar')
    cli.add_argument('--new', type=Path, default=STAGE / 'tprt-p5.jar')
    cli.add_argument('--work', type=Path, default=STAGE / 'scenes')
    cli.add_argument('--run', action='store_true')
    cli.add_argument('--offline', action='store_true')
    cli.add_argument('--resume', action='store_true', help='Reuse completed trials with the same JAR hashes')
    opts = cli.parse_args()
    info = report(opts)
    (opts.work / 'summary.json').write_text(json.dumps(info, indent=2) + '\n', encoding='utf-8')
    for name, item in info['results'].items():
        print(name, item['changePct'], 'REVIEW' if item['needsReview'] else '')
