"""Summarize paired trials captured by the opt-in Forge benchmark. Python 3.10+."""
from collections import defaultdict
from math import ceil
from pathlib import Path
from statistics import median
import json

OUT = Path(__file__).resolve().parents[2] / 'build/p2'


def percentile(values, p):
    return sorted(values)[ceil(len(values) * p / 100) - 1]


def summarize(samples):
    groups = defaultdict(lambda: defaultdict(dict))
    for sample in samples:
        trial = groups[(sample['task'], sample['n'])][sample['round']]
        arm = sample['arm']
        if arm in trial or sample['calls'] <= 0 or sample['nanos'] <= 0:
            raise ValueError(f'Invalid or repeated sample: {sample}')
        trial[arm] = sample
    expected = {(k, n) for k in ('slash', 'guard') for n in (0, 1, 8, 64, 256)}
    if set(groups) != expected | {('worldQuery', 64), ('serverTick', 64)}:
        raise ValueError('Incomplete trial set')
    for (task, size), group in sorted(groups.items()):
        if len(group) != (180 if task in ('worldQuery','serverTick') else 21):
            raise ValueError(f'Unexpected number of {task} trials')
        row = dict(task=task, size=size, trials=len(group))
        for arm in ('sort', 'repeatSort', 'scan'):
            values = [trial[arm]['nanos'] / trial[arm]['calls'] for trial in group.values()]
            row[arm] = dict(p50=round(median(values), 2), p95=round(percentile(values, 95), 2),
                            p99=round(percentile(values, 99), 2))
            if task != 'serverTick':
                row[arm]['bytes'] = round(median(trial[arm]['bytes'] / trial[arm]['calls']
                                                  for trial in group.values()), 2)
        for q in ('p50','p95','p99'):
            baseline = row['sort'][q]
            row[q + 'ChangePct'] = round(100 * (row['scan'][q] - baseline) / baseline, 2)
            row[q + 'RepeatPct'] = round(100 * (row['repeatSort'][q] - baseline) / baseline, 2)
        yield row


if __name__ == '__main__':
    rows = list(summarize(json.loads((OUT / 'timings.json').read_bytes())))
    (OUT / 'summary.json').write_text(json.dumps(rows, indent=2) + '\n', encoding='utf-8')
    print('Task N | p50 ns (sort / repeat / scan) | p95 % (repeat / scan) | bytes (sort / scan)')
    for row in rows:
        print(row['task'], row['size'], '|', *(row[k]['p50'] for k in ('sort','repeatSort','scan')),
              '|', row['p95RepeatPct'], row['p95ChangePct'], '|', row['sort'].get('bytes','-'), row['scan'].get('bytes','-'))
