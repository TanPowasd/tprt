"""Run and summarize paired P4 GameTest JVMs. Python 3.10+, no third-party packages."""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
from collections import defaultdict
from math import ceil
from pathlib import Path
from statistics import mean, median

ROOT = Path(__file__).resolve().parents[2]
BUILD = ROOT / 'build/p4'
REVISION = 'c562fbf6d967a12a90b9c79b2a4de98fd2a0745c'
ARMS = ('reference', 'repeat', 'candidate')
ORDERS = ((0, 1, 2), (2, 1, 0), (1, 2, 0), (0, 2, 1), (1, 0, 2))
TASKS = {f'{key}/{n}' for n in (0, 1, 8)
         for key in ('curioTick', 'curioHeal', 'curioHurt', 'chthollyHud', 'poolHud')}
TASKS |= {f'{key}/{n}' for n in (1, 32, 256) for key in ('idle', 'drain', 'overflow')}


def measure(folder, reference, offline):
    wrapper = ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    command = [str(wrapper), '--console=plain', '-I', 'tools/p4/benchmark.gradle', 'p4Bench',
               f'-Pp4Reference={str(reference).lower()}', '-Pp4Sustained=true']
    if offline:
        command.append('--offline')
    folder.mkdir(parents=True, exist_ok=True)
    log = folder / 'gradle.log'
    print(f'Running {folder.name} (log in {log})', flush=True)
    with log.open('wb') as out:
        result = subprocess.run(command, cwd=ROOT, stdout=out, stderr=subprocess.STDOUT)
    if result.returncode:
        raise RuntimeError(f'Gradle failed. See {log}')
    for output in ('profile.json', 'ticks.json'):
        shutil.copyfile(BUILD / output, folder / output)


def quantiles(values):
    data = sorted(values)
    return {'p50': round(median(data), 2),
            'p95': round(data[ceil(len(data) * .95) - 1], 2),
            'p99': round(data[ceil(len(data) * .99) - 1], 2)}


def profile(samples):
    groups = defaultdict(dict)
    for sample in samples:
        task = f"{sample['task']}/{sample['size']}"
        pair = sample['round'], sample['arm']
        if (pair in groups[task] or sample['calls'] <= 0 or sample['ns'] <= 0 or sample['bytes'] < 0):
            raise ValueError(f'Bad or repeated sample {sample}')
        groups[task][pair] = sample
    if set(groups) != TASKS:
        raise ValueError('Unexpected probe set')
    rows = {}
    for task, pairs in groups.items():
        if set(pairs) != {(i, j) for i in range(31) for j in range(2)}:
            raise ValueError('Incomplete trials for ' + task)
        rows[task] = quantiles(s['ns'] / s['calls'] for s in pairs.values())
        rows[task]['bytes'] = round(median(s['bytes'] / s['calls'] for s in pairs.values()), 2)
    return rows


def load(folder, reference):
    data = json.loads((folder / 'profile.json').read_bytes())
    ticks = json.loads((folder / 'ticks.json').read_bytes())
    if (ticks['reference'] is not reference or ticks['players'] != 64 or ticks['warmup'] != 2400
            or ticks['packets'] != 4800 or ticks['packetBytes'] != 96000):
        raise ValueError(f'Wrong benchmark build, workload or packet cadence in {folder}')
    for key in ('hudNanos', 'hudBytes', 'serverNanos'):
        if len(ticks[key]) != 6000 or min(ticks[key]) <= 0:
            raise ValueError(f'Invalid {key} in {folder}')
    if not data['native'] or len(data['fixtures']) != 3:
        raise ValueError(f'Unexpected pool backend or loadouts in {folder}')
    rows = profile(data['samples'])
    rows['hudTick'] = quantiles(ticks['hudNanos'])
    rows['hudTick']['bytes'] = round(mean(ticks['hudBytes']), 2)
    rows['serverTick'] = quantiles(ticks['serverNanos'])
    return data['fixtures'], rows, {'collections': ticks['collections'], 'elapsedNs': ticks['measuredNanos']}


def summary(run=False, offline=False):
    fixture = None
    rounds = []
    values = defaultdict(list)
    for i, order in enumerate(ORDERS, 1):
        trial = {}
        for index in order:
            arm = ARMS[index]
            folder = BUILD / 'runs' / f'{i:02}-{arm}'
            if run:
                measure(folder, arm != 'candidate', offline)
            scenario, rows, runtime = load(folder, arm != 'candidate')
            if fixture is None:
                fixture = scenario
            if fixture != scenario:
                raise ValueError(f'Fixture, event outcome or network change in {folder}')
            for task, row in rows.items():
                for key, value in row.items():
                    values[task, arm, key].append(value)
            trial[arm] = {**runtime, **{k: v for k, v in rows.items()
                                         if k.startswith('chthollyHud/') or k.endswith('Tick')}}
        rounds.append(trial)
    medians = {}
    for (task, arm, key), observations in sorted(values.items()):
        medians.setdefault(task, {}).setdefault(arm, {})[key] = median(observations)
    review = {}
    for task, arms in medians.items():
        # Use paired reference runs for drift. This is a review trigger, not a confidence interval.
        change = 100 * (arms['candidate']['p95'] / arms['reference']['p95'] - 1)
        drift = max(abs(100 * (repeat / first - 1)) for first, repeat in
                    zip(values[task, 'reference', 'p95'], values[task, 'repeat', 'p95'], strict=True))
        review[task] = {'changePct': round(change, 2), 'maxAbsRepeatPct': round(drift, 2),
                        'needsReview': change > max(3, drift)}
    return {'baseline': REVISION, 'timingUnit': 'ns', 'players': 64, 'warmupTicks': 2400,
            'sampleTicks': 6000, 'packetsPerRun': 4800, 'payloadBytesPerRun': 96000,
            'fixtures': fixture, 'medianOfProcesses': medians, 'p95Review': review, 'rounds': rounds}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--run', action='store_true', help='launch all 15 JVMs before summarizing')
    parser.add_argument('--offline', action='store_true', help='use cached Gradle dependencies')
    args = parser.parse_args()
    report = summary(args.run, args.offline)
    (BUILD / 'summary.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    for key, row in report['medianOfProcesses'].items():
        print(key, 'p50 ns', *(row[arm]['p50'] for arm in ARMS),
              'p95 ns', *(row[arm]['p95'] for arm in ARMS),
              'bytes', *(row[arm].get('bytes', '-') for arm in ARMS))
        if report['p95Review'][key]['needsReview']:
            print('  Investigate p95 regression', report['p95Review'][key])
